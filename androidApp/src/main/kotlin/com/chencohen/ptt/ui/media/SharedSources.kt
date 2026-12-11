package com.chencohen.ptt.ui.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Whether Talk can read a shared picture or video again later, when someone opens it and asks for its original
 * (2026-11-30, hen: no full photo access, "stored temporarily until the file gets uploaded to the server, then deleted"):
 * the sender keeps no copy, so the original is read again from where it was picked. That works for an item whose pass
 * Talk could keep (the photo picker's, Open document's) and for Talk's own files. Anything else (a Share from another
 * app, a gallery's one-time pass) is copied into Talk's storage until its original is on the server (it goes up like any
 * other, when asked for or with Upload my originals, 2026-12-11; then the copy is deleted). Talk asks for no photo
 * permission.
 */
internal object SharedSources {
    /** The items of [uris] Talk could not read again later as things stand; keeps each pass it can on the way. */
    suspend fun notReadableLater(context: Context, uris: List<String>): List<String> = withContext(Dispatchers.IO) {
        uris.filterNot { readableLater(context, Uri.parse(it)) }
    }

    private fun readableLater(context: Context, uri: Uri): Boolean {
        if (uri.authority == context.packageName + ".calls") return true
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        return context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    }

    /**
     * [uris] with each one Talk couldn't read again later replaced by a copy in Talk's own storage (files/media-copies,
     * out of the cache; the app has no backup), the original's bytes as Android gives them (the photo picker hides a
     * picture's place). One that can't be read stays as it was.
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
        val input = resolver.openInputStream(uri) ?: return null
        input.use { i -> file.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".calls", file).toString()
    }.getOrNull()
}
