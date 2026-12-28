package com.chencohen.ptt.backup

import com.chencohen.ptt.media.MediaCrypto
import com.chencohen.ptt.media.MediaSharing
import com.chencohen.ptt.media.OriginalOnServer
import com.chencohen.ptt.media.PackedOriginal
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.MessageStatus
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.shownAt
import kotlin.io.encoding.Base64

/**
 * The files of a message that go to Journal: a picture's biggest preview, a video's 1080p clip, the original of either
 * once it is on the server, and a voice message. Not from a private message ([TextMessage.secret]), a deleted one, or one
 * the server hasn't taken. Files that are neither pictures nor videos, and pushes, aren't backed up yet.
 */
internal class BackupFiles(
    /** This phone's user, and how a user or a group's chat is called here. */
    private val me: () -> String?,
    private val nameOf: (chatOrUser: String) -> String,
    /** The key of an item's part, and of its original with its blob when it went up ([MediaSharing]). */
    private val partKey: (item: AttachmentContent, part: com.chencohen.ptt.messaging.PartContent, kind: MediaCrypto.Part) -> ByteArray,
    private val original: (messageId: String, item: AttachmentContent) -> OriginalOnServer?,
) {
    fun of(m: TextMessage): List<BackupFile> {
        if (m.deleted || m.secret || m.covered || m.status == MessageStatus.PENDING || m.status == MessageStatus.FAILED) return emptyList()
        val voice = m.clip?.takeIf { it.kind == ClipKind.VOICE && MediaSharing.validBlob(it.id) }
        val items = m.media?.items.orEmpty()
        if (voice == null && items.isEmpty()) return emptyList()
        val from = (if (m.outgoing) me() else m.author ?: m.user) ?: return emptyList()

        fun file(
            item: Int, blob: String, key: ByteArray, name: String, mime: String, kind: BackupFile.Kind, caption: String = "",
            takenAt: Long = 0, width: Int = 0, height: Int = 0, durationMs: Long = 0, previewOf: BackupFile.Original? = null, isVoice: Boolean = false,
        ) = BackupFile(
            messageId = m.id, item = item, blob = blob, voice = isVoice, key = key, fileName = name, mimeType = clean(mime), kind = kind,
            takenAt = takenAt, width = width, height = height, durationMs = durationMs, previewOf = previewOf,
            chat = Group.idOf(m.user) ?: m.user, chatName = clean(nameOf(m.user)), from = from, fromName = clean(if (m.outgoing) from else nameOf(from)),
            mine = m.outgoing, sentAt = m.shownAt, caption = caption.take(MAX_CAPTION),
        )

        if (voice != null) {
            val key = runCatching { Base64.decode(voice.key) }.getOrNull()?.takeIf { it.size == MediaCrypto.KEY_BYTES } ?: return emptyList()
            // The same name on every phone, for the same message.
            return listOf(
                file(0, voice.id, key, "Voice message ${stamp(m.shownAt)}.opus", "audio/ogg", BackupFile.Kind.AUDIO, durationMs = voice.durationMs, isVoice = true),
            )
        }
        return items.flatMapIndexed { at, item ->
            val kind = when (item.kind) {
                MediaKind.IMAGE -> BackupFile.Kind.PHOTO
                MediaKind.VIDEO -> BackupFile.Kind.VIDEO
                else -> return@flatMapIndexed emptyList()
            }
            val caption = item.text.ifBlank { m.media?.caption.orEmpty() }
            val name = nameOf(item, m)
            val there = original(m.id, item)?.takeIf { MediaSharing.validBlob(it.blob) }
            // One that went up packed is a JPEG XL there, and Journal gets that file.
            val packed = there?.packing
            val fileName = if (packed == null) name else name.substringBeforeLast('.') + ".jxl"
            val out = mutableListOf<BackupFile>()
            val photo = kind == BackupFile.Kind.PHOTO
            val part = if (photo) item.previews.maxByOrNull { it.width } else item.clip
            if (part != null && !part.growing && MediaSharing.validBlob(part.blob)) {
                val key = partKey(item, part, if (photo) MediaCrypto.Part.PREVIEW else MediaCrypto.Part.CLIP)
                // A preview of only a part of the picture is a picture of its own: its original doesn't take its place.
                val whole = !photo || item.drawnCrop == null
                val of = if (whole && item.sha256.size == 32 && item.size > 0) BackupFile.Original(packed?.sha256 ?: hex(item.sha256), packed?.size ?: item.size, fileName) else null
                if (key.size == MediaCrypto.KEY_BYTES) {
                    val previewName = name.substringBeforeLast('.') + extension(part.mime, if (photo) ".jxl" else ".mp4")
                    out += file(
                        at, part.blob, key, previewName, part.mime.ifEmpty { if (photo) "image/jxl" else "video/mp4" }, kind, caption,
                        item.takenAt, part.width, part.height, if (photo) 0 else item.durationMs, of,
                    )
                }
            }
            there?.let {
                out += file(at, it.blob, it.key, fileName, if (packed == null) item.mime else PackedOriginal.MIME, kind, caption, item.takenAt, item.width, item.height, if (photo) 0 else item.durationMs)
            }
            out
        }
    }

    /** The original's name; one without a name gets the time it was taken or sent. */
    private fun nameOf(item: AttachmentContent, m: TextMessage): String {
        val given = clean(item.name.substringAfterLast('/').substringAfterLast('\\')).trim()
        val dot = given.lastIndexOf('.').takeIf { it > 0 && given.length - it <= 6 } ?: given.length
        val base = given.substring(0, dot).ifBlank { "Talk ${stamp(item.takenAt.takeIf { it > 0 } ?: m.shownAt)}" }
        val end = given.substring(dot).ifEmpty { extension(item.mime, if (item.kind == MediaKind.VIDEO) ".mp4" else ".jpg") }
        return base + end
    }

    companion object {
        /** A name's length: at most 300 bytes at the server. */
        private const val MAX_NAME = 80
        private const val MAX_CAPTION = 8_000

        /** [text] without control characters, cut to what the server takes (never inside a surrogate pair). */
        internal fun clean(text: String): String {
            val plain = text.filter { !it.isISOControl() }
            if (plain.length <= MAX_NAME) return plain
            // A file's ending stays.
            val end = plain.substring(plain.lastIndexOf('.').takeIf { it > 0 && plain.length - it <= 6 } ?: plain.length)
            return plain.take(MAX_NAME - end.length).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it } + end
        }

        private fun extension(mime: String, otherwise: String): String = when (mime) {
            "image/jxl" -> ".jxl"
            "image/jpeg" -> ".jpg"
            "image/png" -> ".png"
            "image/heic", "image/heif" -> ".heic"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            "video/mp4" -> ".mp4"
            "video/quicktime" -> ".mov"
            else -> otherwise
        }

        /** [at] in UTC as 20261103_120000. */
        internal fun stamp(at: Long): String =
            kotlin.time.Instant.fromEpochMilliseconds(at).toString().take(19).filter { it.isDigit() || it == 'T' }.replace('T', '_')

        private fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}
