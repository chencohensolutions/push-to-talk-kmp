package com.chencohen.ptt.ui.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Whether Talk can read a shared picture or video again later, when someone opens it and asks for its original
 * (2026-11-30, hen): the sender keeps no copy, so the original is read again from where it was picked. That works for
 * a gallery item with access to all photos, for an item whose pass Talk could keep (the photo picker's, Open
 * document's), and for Talk's own files. Anything else (a Share from another app, a gallery's one-time pass) is
 * either covered by asking for all photos, only then and with why, or copied into Talk's storage until its original
 * is on the server (MediaSharing.uploadAhead uploads it at once and deletes the copy). Google Play's build may not get all photos (its policy prefers the picker): the copy is that path.
 */
internal object SharedSources {
    private const val PREFS = "media"
    private const val DECLINED_AT = "allPhotosDeclinedAt"

    /** How long a "Keep a copy" answer holds before Talk explains and asks again. */
    private const val ASK_AGAIN_MS = 30L * 24 * 60 * 60 * 1000

    /** The items of [uris] Talk could not read again later as things stand; keeps each pass it can on the way. */
    suspend fun notReadableLater(context: Context, uris: List<String>): List<String> = withContext(Dispatchers.IO) {
        uris.filterNot { readableLater(context, Uri.parse(it)) }
    }

    private fun readableLater(context: Context, uri: Uri): Boolean {
        if (uri.authority == context.packageName + ".calls") return true
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        if (context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }) return true
        return galleryItem(uri) && hasAllPhotos(context)
    }

    /** An item of the phone's gallery, which access to all photos lets Talk read again (not the picker's own URIs). */
    fun galleryItem(uri: Uri): Boolean = uri.authority == MediaStore.AUTHORITY && uri.pathSegments.firstOrNull() != "picker"

    /** Whether to explain and ask for all photos now: some of [unreadable] are gallery items, and no recent "Keep a copy". */
    fun shouldAsk(context: Context, unreadable: List<String>): Boolean {
        if (hasAllPhotos(context) || unreadable.none { galleryItem(Uri.parse(it)) }) return false
        val declined = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(DECLINED_AT, 0L)
        return System.currentTimeMillis() - declined >= ASK_AGAIN_MS
    }

    /** "Keep a copy instead": asked again after [ASK_AGAIN_MS]. */
    fun declined(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(DECLINED_AT, System.currentTimeMillis()).apply()
    }

    /**
     * [uris] with each one Talk couldn't read again later replaced by a copy in Talk's own storage (files/media-copies,
     * out of the cache; the app has no backup), the original's bytes with its place where Android gives them. One that
     * can't be read stays as it was.
     */
    suspend fun withCopies(context: Context, uris: List<String>): List<String> {
        val unreadable = notReadableLater(context, uris).toSet()
        if (unreadable.isEmpty()) return uris
        return withContext(Dispatchers.IO) { uris.map { if (it in unreadable) copy(context, Uri.parse(it)) ?: it else it } }
    }

    private fun copy(context: Context, uri: Uri): String? = runCatching {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
        // In files/media-copies, which the FileProvider serves: opened in another app, it goes as a content URI.
        val dir = File(context.filesDir, "media-copies").apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.$ext")
        val original = if (uri.authority == MediaStore.AUTHORITY) runCatching { MediaStore.setRequireOriginal(uri) }.getOrDefault(uri) else uri
        val input = runCatching { resolver.openInputStream(original) }.getOrNull() ?: resolver.openInputStream(uri) ?: return null
        input.use { i -> file.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".calls", file).toString()
    }.getOrNull()
}
