package com.chencohen.ptt.ui.film

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.OrientationEventListener
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmBox
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * The screen of Talk's camera: Film live ([FilmActivity]), the photo series ([SeriesActivity]) and the camera test have it in common. It fills the screen, and
 * leaving it, or locking the phone, ends the film.
 */
abstract class FilmCameraActivity : ComponentActivity() {
    /** The camera, made as the screen is. */
    protected abstract fun camera(): Filmer

    protected lateinit var filmer: Filmer
        private set
    private var allowed by mutableStateOf(false)
    private var shown = false

    private val turned = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) = readTurn()
    }

    /** How the phone is held, whatever way the screen is turned: photos go by it. */
    private val holding by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val from = abs((orientation - filmer.held + 540) % 360 - 180)
                // Past the middle between two by a little, so it doesn't go back and forth there.
                if (from > 55) filmer.held = (orientation + 45) / 90 % 4 * 90
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Nothing but the picture and its controls; a swipe from an edge shows the bars for a moment.
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        filmer = camera()
        filmer.picture.vivid = display?.isHdr == true
        readTurn()
        getSystemService(DisplayManager::class.java).registerDisplayListener(turned, null)
        allowed = granted()
        setContent {
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                allowed = granted()
                if (allowed && shown) filmer.start()
            }
            filmer.onAskPlace = { runOnUiThread { ask.launch(FilmSite.PERMISSIONS) } }
            LaunchedEffect(Unit) { if ((!allowed || !FilmSite.allowed(this@FilmCameraActivity)) && savedInstanceState == null) ask.launch(WANTED + FilmSite.PERMISSIONS) }
            @OptIn(ExperimentalComposeUiApi::class)
            Box(Modifier.fillMaxSize().background(Color.Black).semantics { testTagsAsResourceId = true }) {
                if (allowed) {
                    Camera()
                } else {
                    Words(
                        stringResource(R.string.film_allow), FilmType.Row,
                        Modifier.align(Alignment.Center).testTag("film-allow").background(FilmColors.Hand, CircleShape).clickable { ask.launch(WANTED) }.padding(20.dp, 14.dp),
                        color = FilmColors.Ink,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        shown = true
        holding.enable()
        if (allowed) filmer.start()
    }

    override fun onStop() {
        shown = false
        holding.disable()
        filmer.stop()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        super.onStop()
    }

    override fun onDestroy() {
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(turned)
        filmer.release()
        super.onDestroy()
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Camera() {
        val state by filmer.state.collectAsState()
        // Back from a hand at the screen's edge must not end a film: Stop does, held.
        BackHandler(state.filming || state.ending) {}
        val density = LocalDensity.current
        val size = LocalWindowInfo.current.containerSize
        val cut = WindowInsets.displayCutout
        // Upright the hidden bars' room is kept, so nothing sits under the clock or the home line when they show; sideways
        // the height is needed.
        val bars = size.height > size.width
        val top = maxOf(cut.getTop(density), if (bars) WindowInsets.statusBarsIgnoringVisibility.getTop(density) else 0)
        val bottom = maxOf(cut.getBottom(density), if (bars) WindowInsets.navigationBarsIgnoringVisibility.getBottom(density) else 0)
        val edges = FilmEdges(cut.getLeft(density, LayoutDirection.Ltr) / density.density, top / density.density, cut.getRight(density, LayoutDirection.Ltr) / density.density, bottom / density.density)
        val screen = remember { arrayOfNulls<SurfaceView>(1) }
        Screen(state, edges, { box -> screen[0]?.let { brightness(it, box, density.density) } }) { place ->
            AndroidView(
                factory = { context ->
                    SurfaceView(context).apply {
                        screen[0] = this
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {}
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = filmer.picture.setScreen(holder.surface, width, height)
                            override fun surfaceDestroyed(holder: SurfaceHolder) = filmer.picture.setScreen(null, 0, 0)
                        })
                    }
                },
                modifier = place,
            )
        }
    }

    /** What is over the camera's [picture] and where that is: Film live's, unless the camera has its own. */
    @Composable
    protected open fun Screen(state: FilmState, edges: FilmEdges, light: suspend (FilmBox) -> Float?, picture: @Composable (Modifier) -> Unit) =
        FilmScreen(state, filmer, edges, ::film, ::finish, light, picture)

    /** How bright the camera's picture is in [box] of the screen, by a few points of it; null when it can't be read now. */
    private suspend fun brightness(picture: SurfaceView, box: FilmBox, density: Float): Float? {
        val at = IntArray(2).also(picture::getLocationInWindow)
        val part = Rect((box.x * density).toInt() - at[0], (box.y * density).toInt() - at[1], (box.right * density).toInt() - at[0], (box.bottom * density).toInt() - at[1])
        if (!part.intersect(0, 0, picture.width, picture.height) || !picture.holder.surface.isValid) return null
        val small = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        return suspendCancellableCoroutine { on ->
            try {
                PixelCopy.request(picture, part, small, { how -> if (on.isActive) on.resume(if (how == PixelCopy.SUCCESS) small.brightness() else null) }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) {
                // Its surface went just now.
                on.resume(null)
            }
        }
    }

    private fun granted() = WANTED.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    protected fun readTurn() {
        if (filmer.state.value.filming) return
        filmer.picture.rotation = display?.rotation ?: 0
        filmer.held = (360 - filmer.picture.rotation * 90) % 360
    }

    /** Starts or ends the film; the screen keeps its turn while filming, as the films do. */
    private fun film() {
        if (filmer.state.value.filming) {
            filmer.end()
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            readTurn()
            filmer.film()
        }
    }

    private companion object {
        val WANTED = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    }
}
