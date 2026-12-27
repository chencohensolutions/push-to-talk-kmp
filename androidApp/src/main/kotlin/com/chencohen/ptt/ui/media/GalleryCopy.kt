package com.chencohen.ptt.ui.media

import android.content.ContentValues
import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.chencohen.ptt.media.GallerySave
import com.chencohen.ptt.media.JxlBoxes
import com.chencohen.ptt.media.OriginalState
import com.chencohen.ptt.media.OriginalStream
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The viewer's Save to Gallery (2026-12-24, hen; "Show in Gallery" from 2026-11-28, only once the original was here): a
 * picture or video copied into Pictures/Talk or Movies/Talk, an entry Talk owns, so taking it out again needs no
 * permission. The original untouched (EXIF and place kept) when there is one, else the preview; the rules are
 * [GallerySave]'s. Which entry is whose is kept in the "talk_gallery" preferences, by "message/item"; an entry deleted
 * in the Gallery counts as not saved. A copy goes on when the viewer is closed.
 */
internal object GalleryCopy {
    /** Beside an entry in the preferences: it is only the preview. */
    private const val PREVIEW = "#preview"

    private val _saving = MutableStateFlow<Set<String>>(emptySet())

    /** The items being saved or taken out now. */
    val saving: StateFlow<Set<String>> = _saving.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences("talk_gallery", Context.MODE_PRIVATE)

    /** What of item [key] is in the Gallery now. */
    fun saved(context: Context, key: String): GallerySave.Saved {
        val prefs = prefs(context)
        val uri = prefs.getString(key, null)?.let(Uri::parse) ?: return GallerySave.Saved.NO
        val there = runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
        if (!there) {
            prefs.edit().remove(key).remove(key + PREVIEW).apply()
            return GallerySave.Saved.NO
        }
        return if (prefs.getBoolean(key + PREVIEW, false)) GallerySave.Saved.PREVIEW else GallerySave.Saved.ORIGINAL
    }

    /** Runs [work] for item [key], one at a time ([saving]); it isn't cut short when the viewer closes. */
    fun run(context: Context, key: String, work: suspend () -> Unit) {
        if (key in _saving.value) return
        _saving.update { it + key }
        (context.applicationContext as com.chencohen.ptt.TalkApp).scope.launch(Dispatchers.IO) {
            try {
                work()
            } finally {
                _saving.update { it - key }
            }
        }
    }

    /**
     * Copies [item] into the Gallery, the best there is of it by [state], in place of a preview saved before; what is
     * there now ([GallerySave.Saved.NO]: it couldn't be read). [preview]: a picture's; [original] and [clip]: a video's
     * original on the server and its preview clip, read as they come; [fetchClip] keeps the clip here first, which asks
     * the sharer again when the server let it go.
     */
    suspend fun save(
        context: Context,
        key: String,
        item: AttachmentContent,
        state: OriginalState?,
        preview: suspend () -> ByteArray?,
        original: () -> OriginalStream?,
        clip: () -> OriginalStream?,
        fetchClip: suspend () -> Boolean,
    ): GallerySave.Saved {
        val from = GallerySave.from(item, state) ?: return GallerySave.Saved.NO
        val before = prefs(context).getString(key, null)?.let(Uri::parse)
        val video = item.kind == MediaKind.VIDEO
        val uri = when (from) {
            GallerySave.From.ORIGINAL -> insert(context, item, mimeOf(item), nameOf(item)) { to -> openPath(context, (state as OriginalState.Ready).path).use { it.copyTo(to) } }
            GallerySave.From.STREAM -> insert(context, item, mimeOf(item), nameOf(item)) { to -> copy(original(), to) }
            GallerySave.From.PREVIEW -> {
                val name = nameOf(item).substringBeforeLast('.')
                if (video) {
                    insert(context, item, "video/mp4", "$name.mp4") { to -> copy(clip(), to) }
                        ?: if (fetchClip()) insert(context, item, "video/mp4", "$name.mp4") { to -> copy(clip(), to) } else null
                } else {
                    val file = File.createTempFile("gallery", ".jpg", context.cacheDir)
                    try {
                        if (preview()?.let { previewJpeg(it, file) } != true) null else {
                            dated(file, item)
                            insert(context, item, "image/jpeg", "$name.jpg") { to -> file.inputStream().use { it.copyTo(to) } }
                        }
                    } finally {
                        file.delete()
                    }
                }
            }
        } ?: return GallerySave.Saved.NO
        val whole = from != GallerySave.From.PREVIEW
        prefs(context).edit().putString(key, uri.toString()).apply { if (whole) remove(key + PREVIEW) else putBoolean(key + PREVIEW, true) }.apply()
        if (before != null) runCatching { context.contentResolver.delete(before, null, null) }
        return if (whole) GallerySave.Saved.ORIGINAL else GallerySave.Saved.PREVIEW
    }

    /** Takes item [key]'s copy out of the Gallery (Talk's own copy only; the original Talk keeps stays). */
    fun remove(context: Context, key: String) {
        val uri = prefs(context).getString(key, null)?.let(Uri::parse)
        if (uri != null) runCatching { context.contentResolver.delete(uri, null, null) }
        prefs(context).edit().remove(key).remove(key + PREVIEW).apply()
    }

    /** A new entry with what [write] writes, hidden until it is whole; null (and no entry) when it fails. */
    private suspend fun insert(context: Context, item: AttachmentContent, mime: String, name: String, write: suspend (OutputStream) -> Unit): Uri? {
        val video = item.kind == MediaKind.VIDEO
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Talk")
            if (item.takenAt > 0) put(MediaStore.MediaColumns.DATE_TAKEN, item.takenAt)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val resolver = context.contentResolver
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        return try {
            resolver.openOutputStream(uri)!!.use { write(it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            if (e is CancellationException) throw e
            Log.w("GalleryCopy", "couldn't save to the gallery", e)
            null
        }
    }

    private suspend fun copy(from: OriginalStream?, to: OutputStream) {
        val stream = checkNotNull(from) { "nothing to read" }
        try {
            while (true) to.write(stream.read() ?: break)
        } finally {
            stream.close()
        }
    }

    private fun openPath(context: Context, path: String): InputStream =
        if (path.startsWith("content:")) checkNotNull(context.contentResolver.openInputStream(Uri.parse(path))) else File(path.removePrefix("file://")).inputStream()

    /** When the picture was taken, written in the preview's JPEG when it doesn't say (one from before 2026-12-26): the Gallery sorts by it. */
    private fun dated(file: File, item: AttachmentContent) {
        if (item.takenAt <= 0) return
        runCatching {
            val at = Instant.ofEpochMilli(item.takenAt).atOffset(ZoneOffset.ofTotalSeconds(item.takenOffsetMin * 60))
            ExifInterface(file.path).apply {
                if (getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null) return
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, at.format(DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.US)))
                setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, at.format(DateTimeFormatter.ofPattern("xxx", Locale.US)))
                saveAttributes()
            }
        }
    }
}

private fun mimeOf(item: AttachmentContent) = item.mime.ifEmpty { if (item.kind == MediaKind.VIDEO) "video/mp4" else "image/jpeg" }

/** The name [item] was sent with, or one made for it. */
private fun nameOf(item: AttachmentContent): String = item.name.ifEmpty {
    "Talk_${item.id.take(12)}." + (android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeOf(item)) ?: if (item.kind == MediaKind.VIDEO) "mp4" else "jpg")
}.replace('/', '_')

/** Preview [bytes] (JPEG XL or JPEG) written to [file] as a JPEG, with its EXIF; false when they aren't a picture. */
private fun previewJpeg(bytes: ByteArray, file: File): Boolean {
    val bitmap = runCatching { if (com.awxkee.jxlcoder.JxlCoder.isJXL(bytes)) com.awxkee.jxlcoder.JxlCoder.decode(bytes) else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return false
    val jpeg = java.io.ByteArrayOutputStream().also { if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it)) return false }.toByteArray()
    val head = JxlBoxes.exif(bytes)?.let { JxlBoxes.jpegHead(it) }
    file.outputStream().use {
        if (head != null) it.write(head)
        it.write(jpeg, if (head != null) 2 else 0, jpeg.size - if (head != null) 2 else 0)
    }
    return true
}

/**
 * Shares item [item] with another app (2026-11-28, hen: "add also share button, preferably the original"): the original
 * when it is here (my own straight from the Gallery; one that came, as a copy named as it was sent, in
 * cache/media-originals/share, the only place the FileProvider serves it from), else the picture's preview as a JPEG.
 * The previous share's copies are cleared first. False when there is nothing to share yet.
 */
internal fun shareItem(context: Context, item: AttachmentContent, original: OriginalState.Ready?, preview: ByteArray?): Boolean {
    val video = item.kind == MediaKind.VIDEO
    val mime = mimeOf(item)
    val uri: Uri = runCatching {
        if (original != null && original.path.startsWith("content:")) return@runCatching Uri.parse(original.path)
        val dir = File(context.cacheDir, "media-originals/share").apply { deleteRecursively(); mkdirs() }
        val name = nameOf(item)
        val file = if (original != null) {
            File(dir, name).also { File(original.path.removePrefix("file://")).inputStream().use { from -> it.outputStream().use { to -> from.copyTo(to) } } }
        } else {
            val bytes = preview ?: return false
            if (video) return false
            File(dir, name.substringBeforeLast('.') + ".jpg").also { if (!previewJpeg(bytes, it)) return false }
        }
        androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.calls", file)
    }.getOrNull() ?: return false
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType(if (original == null && !video) "image/jpeg" else mime)
        .putExtra(android.content.Intent.EXTRA_STREAM, uri)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri("", uri)
    return runCatching { context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}
