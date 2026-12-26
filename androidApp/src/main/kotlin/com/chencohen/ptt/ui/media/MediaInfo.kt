package com.chencohen.ptt.ui.media

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.media.JxlBoxes
import com.chencohen.ptt.media.MediaKeeping
import com.chencohen.ptt.media.OriginalState
import com.chencohen.ptt.media.ServerPart
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.HeldOriginal
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * The viewer's Info (2026-11-28, hen: "reveal the original image exif information and what other cached my device
 * saved about that image and which peer holds what quality of the image"): a sheet over the picture with three parts.
 * The original: its size and type as shared, and every EXIF tag of the file once it is on this phone. On this phone:
 * each preview made for it (its size, and whether it is kept here; the one drawn here marked), and the original (the
 * file shared from here, or the copy fetched, or not here). Who has what: the one who shared it has the original; the
 * others the preview made for their screen, with whether it reached them when this phone knows.
 */
@Composable
internal fun MediaInfoSheet(
    message: TextMessage,
    item: AttachmentContent,
    original: OriginalState?,
    keeping: suspend (messageId: String, itemId: String) -> MediaKeeping?,
    serverParts: suspend (messageId: String, itemId: String) -> List<ServerPart>,
    /** The preview's bytes. */
    preview: suspend () -> ByteArray? = { null },
    /** What the viewer shows now, said first (2026-12-06, hen); null: a file. */
    quality: com.chencohen.ptt.media.ViewerQuality? = null,
    /** Get the original, as the viewer's button. */
    getOriginal: () -> Unit = {},
    /** Who shared it (the viewer's top line): "Ask <sender> for the original". */
    sender: String = "",
    close: () -> Unit,
) {
    val context = LocalContext.current
    val ready = (original as? OriginalState.Ready)?.path
    // Read again a moment later: the others answer what they hold (asked as the sheet opens).
    val kept by produceState<MediaKeeping?>(null, message.id, item.id, ready) {
        value = keeping(message.id, item.id)
        kotlinx.coroutines.delay(INFO_REFRESH)
        value = keeping(message.id, item.id)
    }
    // What the server has: asked once as the sheet opens (and again when the original arrives); null while it is asked.
    val server by produceState<List<ServerPart>?>(null, message.id, item.id, ready) { value = serverParts(message.id, item.id) }
    val path = ready ?: kept?.originalPath
    // The original's, or what its preview carries of it (2026-12-26, hen).
    val exif by produceState<List<Pair<String, String>>?>(null, path) {
        value = withContext(Dispatchers.IO) { if (path != null) exifOf(context, path) else preview()?.let(::exifOf) }
    }
    val names = LocalNames.current
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = close)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.75f).dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Color(0xF21B1F20))
                .clickable(enabled = false) {}
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.media_info), color = Color.White, style = LibraryType.Body, modifier = Modifier.weight(1f))
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = close), contentAlignment = Alignment.Center) {
                    Icon(LibraryIcons.Close, stringResource(R.string.media_info_close), tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }

            // Shown now: the preview (and Get the original) or the original, before the details (2026-12-06, hen).
            quality?.let { ShownNow(it, item, getOriginal, sender) }

            Heading(stringResource(R.string.media_info_original))
            Line(listOfNotNull(
                (item.width.takeIf { it > 0 }?.let { "$it × ${item.height}" }),
                sizeOf(item.size),
                item.mime.ifEmpty { null },
            ).joinToString(" · "))
            if (item.takenAt > 0) Line(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.takenAt)))
            if (item.hasPlace) Line("%.5f, %.5f".format(item.latE7 / 1e7, item.lonE7 / 1e7))
            when {
                exif != null && exif!!.isNotEmpty() -> exif!!.forEach { (tag, value) -> TagRow(tag, value) }
                path == null -> Muted(stringResource(R.string.media_info_exif_later))
                exif == null -> Muted(stringResource(R.string.media_info_reading))
                else -> Muted(stringResource(R.string.media_info_no_exif))
            }

            Heading(stringResource(R.string.media_info_here))
            kept?.parts?.forEach { part ->
                val what = stringResource(if (part.poster) R.string.media_info_poster else if (part.clip) R.string.media_info_clip else R.string.media_info_preview)
                val where = stringResource(if (part.here) R.string.media_info_kept_here else R.string.media_info_not_here)
                Line(listOfNotNull("$what ${part.width} × ${part.height}", part.mime.ifEmpty { null }, sizeOf(part.bytes), where).joinToString(" · ") +
                    if (part.shown) " · " + stringResource(R.string.media_info_drawn_here) else "")
            }
            kept?.let { k ->
                Line(
                    when {
                        k.originalIsSource -> stringResource(R.string.media_info_original_source)
                        k.originalPath != null -> stringResource(R.string.media_info_original_copy, sizeOf(fileSize(context, k.originalPath.orEmpty())) ?: "")
                        else -> stringResource(R.string.media_info_original_not_here)
                    },
                )
                if (k.onlyCopy) Line(stringResource(R.string.media_info_only_copy))
                if (k.sourceUnreadable) Muted(stringResource(R.string.media_info_source_unreadable))
                // Not "nowhere" while the server keeps the uploaded original (originalElsewhere), or has it as asked just now.
                val onServer = server?.any { it.kind == ServerPart.ORIGINAL && it.there == true } == true
                if (k.originalPath == null && !k.originalElsewhere && !onServer) Muted(stringResource(R.string.media_info_nowhere))
                // Until when, from the message's keepDays (MediaSharing.onServerUntil; it was always 29 days).
                when (k.originalOnServerUntil) {
                    0L -> {}
                    Long.MAX_VALUE -> Line(stringResource(R.string.media_info_on_server_kept))
                    else -> Line(
                        stringResource(
                            R.string.media_info_on_server,
                            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(k.originalOnServerUntil)),
                        ),
                    )
                }
            }

            // What the server has, part by part (a HEAD on each blob: asking doesn't mark anything read).
            Heading(stringResource(R.string.media_info_server))
            if (server == null) Muted(stringResource(R.string.media_info_reading))
            server?.forEach { part ->
                val label = when (part.kind) {
                    ServerPart.ORIGINAL -> stringResource(R.string.media_info_server_original)
                    ServerPart.CLIP -> stringResource(R.string.media_info_server_clip, part.width, part.height)
                    else -> stringResource(R.string.media_info_server_preview, part.width, part.height)
                }
                val until = if (part.kind == ServerPart.ORIGINAL && part.there == true) when (kept?.originalOnServerUntil ?: 0L) {
                    0L -> null
                    Long.MAX_VALUE -> stringResource(R.string.media_info_server_forever)
                    else -> stringResource(R.string.media_info_server_until, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(kept?.originalOnServerUntil ?: 0L)))
                } else null
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, color = Color.White, style = LibraryType.Small, modifier = Modifier.weight(1f))
                    when (part.there) {
                        true -> {
                            Dot(true)
                            Text(listOfNotNull(sizeOf(part.bytes), until).joinToString(" · "), color = Color.White, style = LibraryType.Small)
                        }
                        false -> {
                            Dot(false)
                            Text(
                                stringResource(R.string.media_info_server_gone, sizeOf(part.bytes) ?: "").trimEnd(' ', '·'),
                                color = Color(0xFFFF8A80), style = LibraryType.Small,
                            )
                        }
                        null -> Text("?", color = Color(0x99FFFFFF), style = LibraryType.Small)
                    }
                }
            }
            server?.filter { it.there == true }?.sumOf { it.bytes }?.takeIf { it > 0 }?.let { total ->
                Muted(stringResource(R.string.media_info_server_total, sizeOf(total) ?: ""))
            }

            Heading(stringResource(R.string.media_info_who))
            WhoBlocks(kept, server, names)
            if (server?.any { it.kind == ServerPart.ORIGINAL && it.there == true } == true) Muted(stringResource(R.string.media_info_who_note))

            // Every request for this original (2026-11-28, hen: logged, refused ones too).
            if (kept?.requests?.isNotEmpty() == true) {
                Heading(stringResource(R.string.media_info_requests))
                kept?.requests?.asReversed()?.forEach { r -> Line(requestLine(r, names(r.user))) }
            }
        }
    }
}

/** Display names in the viewer's Info (the app sets it: a contact's name, or the user). */
internal val LocalNames = androidx.compose.runtime.staticCompositionLocalOf<(String) -> String> { { it } }

@Composable
private fun Heading(text: String) = Text(text, color = Color(0xFFFF8A80), style = LibraryType.Small, modifier = Modifier.padding(top = 12.dp))

@Composable
private fun Line(text: String) = Text(text, color = Color.White, style = LibraryType.Small)

@Composable
private fun Muted(text: String) = Text(text, color = Color(0x99FFFFFF), style = LibraryType.Small)

@Composable
private fun TagRow(tag: String, value: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(tag, color = Color(0x99FFFFFF), style = LibraryType.Tiny, modifier = Modifier.weight(0.45f))
    Text(value, color = Color.White, style = LibraryType.Tiny, modifier = Modifier.weight(0.55f))
}

private fun sizeOf(bytes: Long): String? = com.chencohen.ptt.util.ByteSizes.info(bytes)

private fun fileSize(context: Context, path: String): Long = runCatching {
    if (path.startsWith("content:")) context.contentResolver.openAssetFileDescriptor(Uri.parse(path), "r")?.use { it.length } ?: 0L
    else File(path.removePrefix("file://")).length()
}.getOrDefault(0L)

/** Every EXIF tag of the file at [path] that has a value, by its name. */
private fun exifOf(context: Context, path: String): List<kotlin.Pair<String, String>> = runCatching {
    val exif = if (path.startsWith("content:")) {
        context.contentResolver.openFileDescriptor(Uri.parse(path), "r")?.use { ExifInterface(it.fileDescriptor).let { e -> read(e) } } ?: emptyList()
    } else read(ExifInterface(path.removePrefix("file://")))
    exif
}.getOrDefault(emptyList())

/** What a preview carries of its original's EXIF. */
private fun exifOf(preview: ByteArray): List<kotlin.Pair<String, String>> = runCatching {
    JxlBoxes.exif(preview)?.let { JxlBoxes.jpegHead(it, end = true) }?.let { read(ExifInterface(it.inputStream())) }
}.getOrNull().orEmpty()

private fun read(exif: ExifInterface): List<kotlin.Pair<String, String>> {
    // A place written over (Settings › Storage) leaves its tags behind, at zero.
    @Suppress("DEPRECATION")
    val place = FloatArray(2).let { exif.getLatLong(it) && (it[0] != 0f || it[1] != 0f) }
    return ExifInterface::class.java.fields
        .filter { it.name.startsWith("TAG_") && it.type == String::class.java }
        .mapNotNull { field -> (field.get(null) as? String) }
        .distinct()
        .filter { place || !it.startsWith("GPS") }
        .mapNotNull { tag -> exif.getAttribute(tag)?.trim()?.takeIf { it.isNotEmpty() && it.length < 200 }?.let { tag to it } }
        .sortedBy { it.first }
}

private val Teal = Color(0xFF5CC1B5)
private val Faint = Color(0x99FFFFFF)

/** A filled teal dot (the server has it), or a hollow red one (it answered that it hasn't). */
@Composable
private fun Dot(there: Boolean) {
    val color = if (there) Teal else Color(0xFFFF8A80)
    Box(
        Modifier.size(8.dp).clip(CircleShape).let {
            if (there) it.background(color) else it.border(1.5.dp, color, CircleShape)
        },
    )
}

/** How a chip of "Who has what" is drawn: coral for the original, teal for the other parts, dashed muted for what isn't there or isn't said. */
private enum class ChipKind { ORIGINAL, PART, MISSING }

private class Chip(val text: String, val kind: ChipKind)

/** One part a holder keeps (or, dashed, the original it doesn't, or that it hasn't said). */
@Composable
private fun PartChip(chip: Chip) {
    val coral = Color(0xFFFF8A80)
    val teal = Color(0xFF4DD0B5)
    val shape = RoundedCornerShape(10.dp)
    val color = when (chip.kind) {
        ChipKind.ORIGINAL -> coral
        ChipKind.PART -> teal
        ChipKind.MISSING -> Faint
    }
    Text(
        chip.text, color = color, style = LibraryType.Tiny, maxLines = 1,
        modifier = Modifier.clip(shape)
            .let { if (chip.kind == ChipKind.MISSING) it else it.background(color.copy(alpha = 0.14f)) }
            .drawBehind {
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = if (chip.kind == ChipKind.MISSING) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null,
                )
                drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()), style = stroke)
            }
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/**
 * Who has what (2026-12-02, layout B): a block for the server, this phone and each other phone (a user with several
 * phones has one for each): its name, when it said so, and a chip for each part it keeps. A part known not to be held
 * isn't shown, except the original, which is then a dashed chip. A phone that hasn't said what it holds shows what is
 * inferred (the one who shared it has the original; one that got the message has the preview made for its screen),
 * else one dashed "hasn't said yet".
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WhoBlocks(kept: MediaKeeping?, server: List<ServerPart>?, names: (String) -> String) {
    if (kept == null) return
    val original = stringResource(R.string.media_info_server_original)
    val clipWord = stringResource(R.string.media_info_clip)
    val posterWord = stringResource(R.string.media_info_poster)
    val here = stringResource(R.string.media_info_chip_original_here)
    val shared = stringResource(R.string.media_info_chip_original_shared)
    val copy = stringResource(R.string.media_info_chip_original_copy)
    val keptWord = stringResource(R.string.media_info_chip_original_kept)
    val unsaid = stringResource(R.string.media_info_chip_unsaid)
    fun widthsOf(widths: List<Int>) = widths.distinct().sortedDescending().map { Chip(it.toString(), ChipKind.PART) }
    fun originalChip(held: Int, source: String) = when (held) {
        HeldOriginal.SOURCE -> Chip(source, ChipKind.ORIGINAL)
        HeldOriginal.COPY -> Chip(copy, ChipKind.ORIGINAL)
        HeldOriginal.KEPT -> Chip(keptWord, ChipKind.ORIGINAL)
        else -> Chip(original, ChipKind.MISSING)
    }

    @Composable
    fun Block(name: String, told: Long, chips: List<Chip>) {
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                name + (told.takeIf { it > 0 }?.let { " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)) } ?: ""),
                color = Color.White, style = LibraryType.Small,
            )
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { chips.forEach { PartChip(it) } }
        }
    }

    // The server: what it has now.
    Block(
        stringResource(R.string.media_info_row_server), 0,
        server?.filter { it.there == true }?.map { part ->
            when (part.kind) {
                ServerPart.ORIGINAL -> Chip(original, ChipKind.ORIGINAL)
                ServerPart.CLIP -> Chip(clipWord, ChipKind.PART)
                else -> Chip(part.width.toString(), ChipKind.PART)
            }
        }?.sortedBy { it.kind.ordinal }.orEmpty().ifEmpty { listOf(Chip(if (server == null) "?" else "–", ChipKind.MISSING)) },
    )
    // This phone.
    val phoneOriginal = when {
        kept.originalIsSource -> Chip(here, ChipKind.ORIGINAL)
        kept.originalPath != null -> Chip(if (kept.onlyCopy) keptWord else copy, ChipKind.ORIGINAL)
        else -> Chip(original, ChipKind.MISSING)
    }
    Block(
        stringResource(R.string.media_info_row_phone), 0,
        listOf(phoneOriginal) +
            kept.parts.filter { it.clip && it.here }.map { Chip(clipWord, ChipKind.PART) } +
            widthsOf(kept.parts.filter { !it.poster && !it.clip && it.here }.map { it.width }) +
            kept.parts.filter { it.poster && it.here }.map { Chip(posterWord, ChipKind.PART) },
    )
    // The others.
    val phones = kept.peers.groupingBy { it.user }.eachCount()
    kept.peers.forEach { peer ->
        val name = names(peer.user).let { n -> if ((phones[peer.user] ?: 0) > 1 && peer.device > 0) stringResource(R.string.media_info_peer_phone, n, peer.device) else n }
        val chips = if (peer.held >= 0) {
            listOf(originalChip(peer.held, shared)) +
                (if (peer.keptClip == true) listOf(Chip(clipWord, ChipKind.PART)) else emptyList()) +
                widthsOf(peer.keptWidths)
        } else when {
            peer.original -> listOf(Chip(shared, ChipKind.ORIGINAL))
            peer.has == true && peer.previewWidth > 0 -> widthsOf(listOf(peer.previewWidth))
            else -> listOf(Chip(unsaid, ChipKind.MISSING))
        }
        Block(name, peer.toldAt, chips)
    }
}

/** How long after opening the sheet it reads again, once the others have answered what they hold. */
private const val INFO_REFRESH = 4_000L

/** One request for an original: who, when, and what came of it. */
@Composable
internal fun requestLine(r: com.chencohen.ptt.media.OriginalRequest, name: String): String {
    val R2 = com.chencohen.ptt.media.RequestResult
    val result = stringResource(
        when (r.result) {
            R2.SENT -> R.string.request_sent
            R2.ON_SERVER -> R.string.request_on_server
            R2.GONE -> R.string.request_gone
            R2.CHANGED -> R.string.request_changed
            R2.FAILED -> R.string.request_failed
            R2.OTHER_CHAT -> R.string.request_other_chat
            R2.NOT_MINE -> R.string.request_not_mine
            R2.NOT_MEMBER -> R.string.request_not_member
            R2.WAITING -> R.string.request_waiting
            R2.DECLINED -> R.string.request_declined
            else -> R.string.request_unknown
        },
    )
    val who = if (r.device > 0) stringResource(R.string.media_info_peer_phone, name, r.device) else name
    return "$who · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(r.at))} · $result"
}

/** The top of Info: what the viewer shows now, the original's resolution, and Get the original while it is offered. */
@Composable
private fun ShownNow(quality: com.chencohen.ptt.media.ViewerQuality, item: AttachmentContent, getOriginal: () -> Unit, sender: String) {
    val original = com.chencohen.ptt.media.ViewerQuality.label(item.width, item.height)
    val size = if (item.width > 0 && item.height > 0) "${item.width} × ${item.height}" else ""
    Column(
        Modifier.padding(top = 4.dp, bottom = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF263033))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            when (quality) {
                is com.chencohen.ptt.media.ViewerQuality.Preview -> stringResource(R.string.media_info_now_preview, quality.label)
                is com.chencohen.ptt.media.ViewerQuality.Coming, is com.chencohen.ptt.media.ViewerQuality.Asked -> stringResource(R.string.media_info_now_coming)
                is com.chencohen.ptt.media.ViewerQuality.Original -> stringResource(R.string.media_info_now_original, quality.label)
            }.trim(),
            color = Color.White, style = LibraryType.Body, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
        if (quality !is com.chencohen.ptt.media.ViewerQuality.Original && original.isNotEmpty()) {
            Text(stringResource(R.string.media_info_original_is, original, size), color = Color(0xFFA9B4B1), style = LibraryType.Tiny)
        }
        // Where the original is, when it isn't on the server (2026-12-06, hen: "a way to see that the original is not on server").
        val preview = quality as? com.chencohen.ptt.media.ViewerQuality.Preview
        if (item.live != null && item.sha256.isEmpty()) Text(stringResource(R.string.live_original_later), color = Color(0xFFA9B4B1), style = LibraryType.Tiny)
        if (preview?.ask == true) Text(stringResource(R.string.media_original_only_there, sender), color = Color(0xFFF0C14B), style = LibraryType.Tiny)
        if (quality is com.chencohen.ptt.media.ViewerQuality.Asked) {
            Text(waitingWords(quality.waitFor, sender, item.size), color = Color(0xFFF0C14B), style = LibraryType.Tiny)
        }
        if (preview?.offer == true) {
            Box(Modifier.padding(top = 6.dp)) { GetOriginalButton(item, original, getOriginal, askFrom = sender.takeIf { preview.ask }) }
        }
    }
}
