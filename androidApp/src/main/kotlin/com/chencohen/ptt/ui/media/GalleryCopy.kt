package com.chencohen.ptt.ui.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind
import java.io.File

/**
 * A received picture or video shown in the phone's Gallery, or no longer (2026-11-28, hen: "i want to be able to view
 * image and mark it as visible in android gallery"): its original copied, untouched (EXIF and place kept), into
 * Pictures/Talk or Movies/Talk, an entry Talk owns, so taking it out again needs no permission. Which entry is whose
 * is kept in the "talk_gallery" preferences, by "message/item"; an entry deleted in the Gallery counts as not shown.
 */
internal object GalleryCopy {
    private fun prefs(context: Context) = context.getSharedPreferences("talk_gallery", Context.MODE_PRIVATE)

    /** Whether item [key]'s copy is in the Gallery now. */
    fun shown(context: Context, key: String): Boolean {
        val uri = prefs(context).getString(key, null)?.let(Uri::parse) ?: return false
        val there = runCatching {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
        if (!there) prefs(context).edit().remove(key).apply()
        return there
    }

    /** Copies the original at [path] (a file, or content:) of [item] into the Gallery; whether it is there now. */
    fun show(context: Context, key: String, path: String, item: AttachmentContent): Boolean {
        if (shown(context, key)) return true
        val video = item.kind == MediaKind.VIDEO
        val mime = item.mime.ifEmpty { if (video) "video/mp4" else "image/jpeg" }
        val name = item.name.ifEmpty { "Talk_${item.id.take(12)}." + (android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (video) "mp4" else "jpg") }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Talk")
            if (item.takenAt > 0) put(MediaStore.MediaColumns.DATE_TAKEN, item.takenAt)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val resolver = context.contentResolver
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return false
        val copied = runCatching {
            val input = if (path.startsWith("content:")) resolver.openInputStream(Uri.parse(path)) else File(path.removePrefix("file://")).inputStream()
            input!!.use { from -> resolver.openOutputStream(uri)!!.use { to -> from.copyTo(to) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }.isSuccess
        if (!copied) {
            runCatching { resolver.delete(uri, null, null) }
            return false
        }
        prefs(context).edit().putString(key, uri.toString()).apply()
        return true
    }

    /** Takes item [key]'s copy out of the Gallery (Talk's own copy only; the original Talk keeps stays). */
    fun hide(context: Context, key: String) {
        val uri = prefs(context).getString(key, null)?.let(Uri::parse)
        if (uri != null) runCatching { context.contentResolver.delete(uri, null, null) }
        prefs(context).edit().remove(key).apply()
    }
}

/**
 * Shares item [item] with another app (2026-11-28, hen: "add also share button, preferably the original"): the original
 * when it is here (my own straight from the Gallery; one that came, as a copy named as it was sent, in
 * cache/media-originals/share, the only place the FileProvider serves it from), else the picture's preview as a JPEG.
 * The previous share's copies are cleared first. False when there is nothing to share yet.
 */
internal fun shareItem(context: Context, item: AttachmentContent, original: com.chencohen.ptt.media.OriginalState.Ready?, preview: ByteArray?): Boolean {
    val video = item.kind == MediaKind.VIDEO
    val mime = item.mime.ifEmpty { if (video) "video/mp4" else "image/jpeg" }
    val uri: Uri = runCatching {
        if (original != null && original.path.startsWith("content:")) return@runCatching Uri.parse(original.path)
        val dir = File(context.cacheDir, "media-originals/share").apply { deleteRecursively(); mkdirs() }
        val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (video) "mp4" else "jpg"
        val name = item.name.ifEmpty { "Talk_${item.id.take(12)}.$ext" }.replace('/', '_')
        val file = if (original != null) {
            File(dir, name).also { File(original.path.removePrefix("file://")).inputStream().use { from -> it.outputStream().use { to -> from.copyTo(to) } } }
        } else {
            val bytes = preview ?: return false
            if (video) return false
            val bitmap = (if (com.awxkee.jxlcoder.JxlCoder.isJXL(bytes)) com.awxkee.jxlcoder.JxlCoder.decode(bytes) else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) ?: return false
            File(dir, name.substringBeforeLast('.') + ".jpg").also { f -> f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it) } }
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
