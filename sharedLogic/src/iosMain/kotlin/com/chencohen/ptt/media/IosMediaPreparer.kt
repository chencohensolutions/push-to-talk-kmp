package com.chencohen.ptt.media

import com.chencohen.ptt.ios.IosMediaFacts
import com.chencohen.ptt.ios.IosMediaHost
import com.chencohen.ptt.ios.IosPreviewData
import com.chencohen.ptt.ios.toByteArray
import com.chencohen.ptt.messaging.CropContent
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.FileSystem
import okio.HashingSource
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import kotlin.coroutines.resume

/**
 * Reads what the user shares on iOS (MediaPreparer, as AndroidMediaPreparer): the facts and the previews come from
 * Swift ([IosMediaHost]: ImageIO, AVFoundation, PhotoKit, the JPEG XL encoder), the rules are the same as Android's.
 * The file itself isn't copied: its source is kept (a Photos identifier, or a file) and read again when someone asks.
 */
class IosMediaPreparer(private val host: IosMediaHost) : MediaPreparer {
    private val fs = FileSystem.SYSTEM

    private suspend fun facts(source: String): IosMediaFacts? = suspendCancellableCoroutine { c -> host.inspect(source) { c.resume(it) } }

    private suspend fun file(source: String): String? = suspendCancellableCoroutine { c -> host.fileFor(source) { c.resume(it) } }

    private fun sha256(path: String): ByteArray? = runCatching {
        HashingSource.sha256(fs.source(path.toPath())).use { hashing ->
            hashing.buffer().use { it.readAll(okio.blackholeSink()) }
            hashing.hash.toByteArray()
        }
    }.getOrNull()

    private fun preview(p: IosPreviewData) = PreparedPreview(p.width, p.height, p.bytes.toByteArray(), p.mime)

    private suspend fun previews(source: String, widths: List<Int>, left: Double, top: Double, right: Double, bottom: Double): List<PreparedPreview> =
        if (widths.isEmpty()) emptyList()
        else suspendCancellableCoroutine { c -> host.previews(source, widths, left, top, right, bottom) { c.resume(it.map(::preview)) } }

    override suspend fun prepare(source: String, widths: (originalWidth: Int) -> List<Int>): PreparedItem? {
        val facts = facts(source) ?: return null
        val path = file(source) ?: return null
        val sha = sha256(path) ?: return null
        val size = fs.metadataOrNull(path.toPath())?.size ?: facts.size
        val previews = if (facts.kind == com.chencohen.ptt.messaging.MediaKind.IMAGE) previews(source, widths(facts.width), 0.0, 0.0, 1.0, 1.0) else emptyList()
        // A picture that couldn't be scaled goes as a plain file, as on Android.
        val kind = if (facts.kind == com.chencohen.ptt.messaging.MediaKind.IMAGE && previews.isEmpty()) com.chencohen.ptt.messaging.MediaKind.FILE else facts.kind
        return PreparedItem(
            kind = kind, mime = facts.mime, name = facts.name, size = size,
            width = if (kind == com.chencohen.ptt.messaging.MediaKind.FILE) 0 else facts.width,
            height = if (kind == com.chencohen.ptt.messaging.MediaKind.FILE) 0 else facts.height,
            durationMs = facts.durationMs, takenAt = facts.takenAt, takenOffsetMin = facts.takenOffsetMin,
            latE7 = facts.latE7, lonE7 = facts.lonE7, hasPlace = facts.hasPlace,
            sha256 = sha, previews = previews, source = source,
        )
    }

    override suspend fun open(source: String): OriginalReader? {
        val path = file(source) ?: return null
        val hashing = runCatching { HashingSource.sha256(fs.source(path.toPath())) }.getOrNull() ?: return null
        val input = hashing.buffer()
        val total = fs.metadataOrNull(path.toPath())?.size ?: -1L
        return object : OriginalReader {
            override val size: Long = total

            override suspend fun read(max: Int): ByteArray? {
                val chunk = ByteArray(minOf(max, MediaCrypto.CHUNK))
                val n = input.read(chunk, 0, chunk.size)
                return if (n < 0) null else chunk.copyOf(n)
            }

            override fun sha256(): ByteArray = hashing.hash.toByteArray()

            override fun close() { runCatching { input.close() } }
        }
    }

    override suspend fun sizeOf(source: String): Long = file(source)?.let { fs.metadataOrNull(it.toPath())?.size } ?: -1L

    override suspend fun crop(source: String, crop: CropContent, widths: (croppedWidth: Int) -> List<Int>): PreparedCrop? {
        val facts = facts(source) ?: return null
        val box = com.chencohen.ptt.ios.IosCrop.box(crop)
        val keptAcross = (facts.width * (box?.w ?: 1.0)).toInt().coerceAtLeast(1)
        val made = previews(source, widths(keptAcross), box?.x ?: 0.0, box?.y ?: 0.0, (box?.x ?: 0.0) + (box?.w ?: 1.0), (box?.y ?: 0.0) + (box?.h ?: 1.0))
        return made.takeIf { it.isNotEmpty() }?.let { PreparedCrop(it) }
    }

    override suspend fun clip(source: String, width: Int, height: Int, durationMs: Long, progress: (Float) -> Unit): PreparedPreview? =
        suspendCancellableCoroutine { c -> host.clip(source, width, height, durationMs, { progress(it.toFloat()) }) { c.resume(it?.let(::preview)) } }

    override suspend fun takenWhere(source: String): TakenWhere? = facts(source)?.let {
        TakenWhere(it.takenAt, it.takenOffsetMin, it.latE7, it.lonE7, it.hasPlace)
    }

    override fun temporaryCopy(source: String): Boolean = host.isCopy(source)

    override fun dropCopy(source: String) = host.dropCopy(source)
}
