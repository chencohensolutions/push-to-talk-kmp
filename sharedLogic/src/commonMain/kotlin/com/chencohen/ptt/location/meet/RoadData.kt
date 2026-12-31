package com.chencohen.ptt.location.meet

import com.chencohen.ptt.graphql.RoadDataQuery
import com.chencohen.ptt.server.ServerHttp
import com.chencohen.ptt.settings.PttSettings
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// The roads on this phone (2026-12-31, hen: the ways to a meeting point are worked out on each phone, which downloads
// the roads once from its own server; docs/screens/location.md, "Roads"). The server hands everyone the same file, so
// it learns that a phone took it and never where anyone is.

/** A version of the road data: its [size] in bytes and its [sha256] in lowercase hex. */
data class RoadData(val version: String, val size: Long, val sha256: String) {
    /** It names a file here and a path of the server: nothing else gets through. */
    val sound: Boolean get() = VERSION.matches(version) && size > 0 && SUM.matches(sha256)

    private companion object {
        val VERSION = Regex("[0-9A-Za-z][0-9A-Za-z.-]{0,63}")
        val SUM = Regex("[0-9a-f]{64}")
    }
}

/** Why the road data didn't come. */
enum class RoadsTrouble {
    /** The server doesn't answer, or the download broke off: what came is kept. */
    NETWORK,

    /** The phone hasn't the room. */
    ROOM,

    /** What came isn't what the server said it is. */
    BROKEN,
}

/** The road data here and at the server, and what goes on with it. */
data class RoadsState(
    /** This phone can plan by roads (Android). */
    val able: Boolean = false,
    /** What is on the phone, whole and checked. */
    val have: RoadData? = null,
    /** What the server had when it was asked last; null: nothing, or not asked. */
    val offer: RoadData? = null,
    /** So many bytes of [offer] are here, while it is being downloaded. */
    val done: Long? = null,
    /** All of it is here and being checked. */
    val checking: Boolean = false,
    val trouble: RoadsTrouble? = null,
    /** A meeting could use it, but it waits for a tap: this is mobile data, or it was deleted here. */
    val asks: Boolean = false,
    /** They were deleted here: they come again only by a tap. */
    val byTap: Boolean = false,
) {
    val busy: Boolean get() = done != null || checking

    /** The server has another version than this phone. */
    val newer: Boolean get() = have != null && offer != null && offer != have
}

/** The server's side of it. */
internal interface RoadsApi {
    /** What the server has now; null: nothing. Throws when it can't be asked. */
    suspend fun offer(): RoadData?

    /** Reads [version] from byte [from] on. False: the server hasn't that version any more. Throws when it breaks off. */
    suspend fun read(version: String, from: Long, onBytes: suspend (ByteArray) -> Unit): Boolean
}

internal class ServerRoadsApi(private val http: ServerHttp) : RoadsApi {
    override suspend fun offer(): RoadData? {
        val answer = http.graphql { it.query(RoadDataQuery()).execute() } ?: throw IllegalStateException("This phone isn't registered")
        answer.exception?.let { throw it }
        // (A server from before the road data doesn't know the question: it has none.)
        return answer.data?.roadData?.let { RoadData(it.version, it.size.toLong(), it.sha256) }
    }

    override suspend fun read(version: String, from: Long, onBytes: suspend (ByteArray) -> Unit): Boolean {
        val client = http.client() ?: throw IllegalStateException("This phone isn't registered")
        return client.prepareGet(http.url("/roads/$version")) {
            if (from > 0) header("Range", "bytes=$from-")
        }.execute { response ->
            if (response.status.value == 404) return@execute false
            // Not from where it was asked: it would be put together wrong.
            if (!response.status.isSuccess() || (from > 0 && response.status.value != 206)) throw IllegalStateException("The roads: ${response.status.value}")
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = channel.readAvailable(buffer)
                if (n < 0) break
                if (n > 0) onBytes(buffer.copyOf(n))
            }
            true
        }
    }
}

/** Where the phone keeps the road data. Called on [Roads]' own thread. */
interface RoadFiles {
    /** What is here, checked when it came. */
    fun kept(): RoadData?

    /** The file of [kept], for the planner. */
    fun path(data: RoadData): String

    /** How much of [data]'s download is here; the beginnings of others are deleted. */
    fun begun(data: RoadData): Long

    /** Adds [bytes] to it. */
    fun add(data: RoadData, bytes: ByteArray)

    /** The SHA-256 of what is downloaded of it, lowercase hex. */
    fun sum(data: RoadData): String

    /** All of it is here and right: it is what is [kept] from now on, and the one before is deleted. */
    fun keep(data: RoadData)

    /** What is downloaded of it is no use. */
    fun drop(data: RoadData)

    /** Everything goes. */
    fun clear()

    /** Bytes free where they are kept; -1: not known. */
    fun free(): Long
}

/**
 * Keeps the road data: gets it when a meeting needs it ([need]) or it is asked for ([get]), goes on with a download that
 * was cut, and takes a newer version's place. On mobile data it waits for a tap, with the size shown. Everything runs on
 * [scope], one thing at a time and apart from the messages: it writes and checks hundreds of megabytes.
 */
internal class Roads(
    private val api: RoadsApi,
    private val files: RoadFiles,
    private val settings: PttSettings,
    private val scope: CoroutineScope,
    /** Wi-Fi, or another network that isn't paid by the megabyte. */
    private val unmetered: () -> Boolean,
    private val now: () -> Long,
) {
    private val _state = MutableStateFlow(RoadsState(able = true, byTap = settings.roadsByTap))
    val state: StateFlow<RoadsState> = _state.asStateFlow()

    private var looked = 0L
    private var neededAt = 0L
    private var getting: Job? = null

    init {
        scope.launch { files.kept()?.let { kept -> _state.update { it.copy(have = kept) } } }
    }

    /** Where the planner reads it; null: it isn't here. */
    fun path(data: RoadData): String = files.path(data)

    /** A meeting of mine is on (said each second while it is): what it could use is got, where that costs nothing. */
    fun need() {
        scope.launch {
            val at = now()
            if (getting?.isActive == true || at - neededAt in 0 until NEED_MS) return@launch
            neededAt = at
            if (looked == 0L || at - looked !in 0 until LOOK_MS) look()
            val s = _state.value
            val offer = s.offer?.takeIf { it != s.have } ?: return@launch _state.update { it.copy(asks = false) }
            // One that was wrong, or had no room, isn't downloaded again each minute.
            val again = s.trouble == null || s.trouble == RoadsTrouble.NETWORK
            if (again && !settings.roadsByTap && unmetered()) load(offer, tapped = false)
            // A newer version isn't worth asking about: the roads there are do.
            else _state.update { it.copy(asks = s.have == null) }
        }
    }

    /** Settings are on screen: what the server has now. */
    fun refresh() {
        scope.launch { if (getting?.isActive != true) look() }
    }

    /** Tapped: whatever the network. */
    fun get() {
        scope.launch {
            if (getting?.isActive == true) return@launch
            settings.roadsByTap = false
            _state.update { it.copy(byTap = false) }
            if (!look()) return@launch _state.update { it.copy(trouble = RoadsTrouble.NETWORK) }
            _state.value.let { s -> s.offer?.takeIf { it != s.have } }?.let { load(it, tapped = true) }
        }
    }

    /** Delete, or a download given up: it comes again only by a tap. */
    fun delete() {
        scope.launch {
            getting?.let {
                it.cancel()
                it.join()
            }
            settings.roadsByTap = true
            files.clear()
            _state.update { RoadsState(able = true, offer = it.offer, byTap = true, asks = it.asks || it.busy) }
        }
    }

    /** Asks the server. False: it doesn't answer, and what is known stays. */
    private suspend fun look(): Boolean {
        val offer = try {
            api.offer()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        looked = now()
        _state.update { it.copy(offer = offer?.takeIf(RoadData::sound)) }
        return true
    }

    private fun load(offer: RoadData, tapped: Boolean) {
        getting = scope.launch {
            _state.update { it.copy(done = 0, trouble = null, asks = false) }
            val trouble = try {
                fetch(offer, tapped)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The phone's storage failed.
                RoadsTrouble.ROOM
            } finally {
                _state.update { it.copy(done = null, checking = false) }
            }
            _state.update { it.copy(trouble = trouble) }
        }
    }

    /** Null: it is here, or it waits for a tap. */
    private suspend fun fetch(first: RoadData, tapped: Boolean): RoadsTrouble? {
        var data = first
        var changed = 0
        var broken = 0
        var idle = 0
        while (true) {
            var here = files.begun(data)
            if (here > data.size) {
                files.drop(data)
                here = 0
            }
            if (here < data.size) {
                val free = files.free()
                if (free >= 0 && free < data.size - here + SPARE) return RoadsTrouble.ROOM
                if (!tapped && !unmetered()) {
                    _state.update { it.copy(asks = it.have == null) }
                    return null
                }
                _state.update { it.copy(done = here) }
                val before = here
                var there = true
                try {
                    var told = here
                    there = api.read(data.version, here) { bytes ->
                        // The Wi-Fi is gone, and nobody said that mobile data will do.
                        if (!tapped && !unmetered()) throw IllegalStateException("mobile data")
                        // (More than was said can't be it: left for the check of its size above.)
                        if (here <= data.size) files.add(data, bytes)
                        here += bytes.size
                        if (here - told >= STEP) {
                            told = here
                            _state.update { it.copy(done = here) }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Broken off: from where it is, a little later.
                }
                if (!there) {
                    // The server has another version by now.
                    if (++changed > 2 || !look()) return RoadsTrouble.NETWORK
                    val next = _state.value.offer ?: return RoadsTrouble.NETWORK
                    if (next == data) return RoadsTrouble.NETWORK
                    if (next == _state.value.have) return null
                    data = next
                    continue
                }
                if (here < data.size) {
                    idle = if (here > before) 0 else idle + 1
                    if (idle >= AGAIN.size) return RoadsTrouble.NETWORK
                    delay(AGAIN[idle])
                    continue
                }
                if (here > data.size) {
                    files.drop(data)
                    if (++broken > 1) return RoadsTrouble.BROKEN
                    continue
                }
            }
            _state.update { it.copy(done = data.size, checking = true) }
            if (files.sum(data) != data.sha256) {
                files.drop(data)
                _state.update { it.copy(checking = false) }
                if (++broken > 1) return RoadsTrouble.BROKEN
                continue
            }
            files.keep(data)
            _state.update { it.copy(have = data) }
            return null
        }
    }

    companion object {
        /** A meeting's need is looked at this often, and the server asked this often. */
        const val NEED_MS = 60_000L
        const val LOOK_MS = 60 * 60_000L

        /** Left free on the phone besides the file. */
        const val SPARE = 200_000_000L

        /** The progress is told each so many bytes. */
        private const val STEP = 500_000L

        /** After a download broke off so many times with nothing new. */
        private val AGAIN = longArrayOf(1_000, 2_000, 5_000, 15_000, 30_000)
    }
}

/** What the meeting's card says of the roads. */
sealed interface RoadsCard {
    /** "Roads: get the streets' data (N MB)", by a tap; [again]: it didn't work the last time. */
    data class Ask(val size: Long, val again: RoadsTrouble?) : RoadsCard
    data class Getting(val done: Long, val size: Long) : RoadsCard {
        val part: Float get() = (done.toDouble() / size).toFloat().coerceIn(0f, 1f)
    }
    data object Checking : RoadsCard

    companion object {
        /** Null: nothing to say. A newer version comes without a word. */
        fun of(s: RoadsState): RoadsCard? {
            val offer = s.offer
            return when {
                !s.able || s.have != null || offer == null -> null
                s.checking -> Checking
                s.done != null -> Getting(s.done, offer.size)
                s.asks || s.trouble != null -> Ask(offer.size, s.trouble)
                else -> null
            }
        }
    }
}
