package com.chencohen.ptt.ui.media

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.chencohen.ptt.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Samsung's Gallery, whose picker picks many (2026-11-28, hen: "can i call galaxy gallery app to pick images?"). */
private const val SAMSUNG_GALLERY = "com.sec.android.gallery3d"

/**
 * The composer's + (2026-11-28, hen): [open] with true picks pictures and videos in Samsung's Gallery (Android's photo
 * picker where there is none), with false files (Open document, kept readable: the original is read again when
 * someone opens it). [picked] gets what was chosen.
 */
@Composable
internal fun rememberMediaPicker(picked: (List<Uri>) -> Unit): (gallery: Boolean) -> Unit {
    val context = LocalContext.current
    val onPicked by rememberUpdatedState(picked)
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onPicked(urisOf(result.data))
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) onPicked(uris)
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { keep(context, it) }
        if (uris.isNotEmpty()) onPicked(uris)
    }
    return { pickGallery ->
        if (pickGallery) {
            val samsung = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                setPackage(SAMSUNG_GALLERY)
            }
            if (samsung.resolveActivity(context.packageManager) != null) {
                runCatching { gallery.launch(samsung) }.onFailure { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
            } else {
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            }
        } else {
            files.launch(arrayOf("*/*"))
        }
    }
}

/** The URIs a picker or a Share gave: its data, or each of its clip's. */
internal fun urisOf(intent: Intent?): List<Uri> {
    intent ?: return emptyList()
    val clip = intent.clipData
    val fromClip = if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else emptyList()
    @Suppress("DEPRECATION")
    val streams = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        else -> emptyList()
    }
    return (streams + fromClip + listOfNotNull(intent.data)).distinct()
}

/** Keeps [uri] readable after this run (a document's grant), where the provider lets it be kept. */
internal fun keep(context: Context, uri: Uri) {
    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
}

/**
 * The phone's own camera, for as many shots as the user takes (2026-11-28, hen: "can the app open the native camera app
 * to take an image? and that image is also be saved on the device outside the app"; "many in one go"). Talk asks the
 * camera for one shot at a time, opening it again after each one until Back, a word saying so. The camera writes into a
 * file of Talk's (cache/shots, through the FileProvider), and Talk puts the shots in the gallery (DCIM/Camera) at the
 * round's end, so they stay there after they are sent. It was handed a gallery entry that was still pending, which only
 * its owner may open: Samsung's camera crashed on OK and the shot was lost (2026-12-22, hen: "the camera crashes
 * without handling the file"). No photo permission is needed (2026-11-30, hen: no full photo access). [taken] gets the
 * shots.
 */
@Composable
internal fun rememberCamera(taken: (List<Uri>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val onTaken by rememberUpdatedState(taken)
    val scope = rememberCoroutineScope()
    // The file of the shot being taken, and those of this round.
    var shot by rememberSaveable { mutableStateOf<String?>(null) }
    var round by rememberSaveable { mutableStateOf(listOf<String>()) }
    fun tell(words: String) = Toast.makeText(context, words, Toast.LENGTH_LONG).show()
    // The round ends (Back in the camera, or it can't be opened): its shots go to the gallery, then to the draft.
    fun finish() {
        val files = round.map(::File)
        round = emptyList()
        if (files.isEmpty()) return
        scope.launch {
            val kept = withContext(Dispatchers.IO) { files.mapNotNull { intoGallery(context, it) } }
            if (kept.size < files.size) tell(context.getString(R.string.chat_camera_not_saved))
            if (kept.isNotEmpty()) onTaken(kept)
        }
    }
    lateinit var next: () -> Unit
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = shot?.let(::File)
        shot = null
        if (file != null && ok && file.length() > 0) {
            round = round + file.path
            tell(context.resources.getQuantityString(R.plurals.chat_camera_more, round.size, round.size))
            next()
        } else {
            file?.delete()
            // The camera says it took one, but nothing is in the file.
            if (ok) tell(context.getString(R.string.chat_camera_not_saved))
            finish()
        }
    }
    next = {
        val dir = File(context.cacheDir, "shots").apply { mkdirs() }
        val file = File(dir, "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".jpg")
        shot = file.path
        try {
            capture.launch(FileProvider.getUriForFile(context, context.packageName + ".calls", file))
        } catch (e: Exception) {
            // No camera app, or it can't be opened now.
            Log.w("MediaPickers", "couldn't open the camera", e)
            shot = null
            tell(context.getString(R.string.chat_camera_cant))
            finish()
        }
    }
    // Talk declares CAMERA, and Android then refuses to open the camera app for it until Talk itself is allowed it.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) next() else tell(context.getString(R.string.chat_camera_cant))
    }
    return {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) next()
        else ask.launch(Manifest.permission.CAMERA)
    }
}

/** Puts the shot in [file] into the gallery (DCIM/Camera, hidden until it is whole) and lets the file go; null when it can't be (the file is kept). */
private fun intoGallery(context: Context, file: File): Uri? {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    var uri: Uri? = null
    return try {
        uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return null
        file.inputStream().use { from -> checkNotNull(resolver.openOutputStream(uri)).use { from.copyTo(it, 256 * 1024) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        file.delete()
        uri
    } catch (e: Exception) {
        Log.w("MediaPickers", "couldn't put a photo in the gallery", e)
        uri?.let { runCatching { resolver.delete(it, null, null) } }
        null
    }
}
