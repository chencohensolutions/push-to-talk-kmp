package com.chencohen.ptt.filmtest

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * "Talk camera test" (debug builds only; docs/screens/film-test.md): films 4K HDR and a 1080p live preview at the same
 * time, to learn what a phone manages before Film live is built. Nothing is sent; both films go to the gallery.
 */
class FilmTestActivity : ComponentActivity() {
    private lateinit var filmer: Filmer
    private var allowed by mutableStateOf(false)
    private var shown = false

    private val turned = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) = readTurn()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        filmer = Filmer(applicationContext)
        readTurn()
        getSystemService(DisplayManager::class.java).registerDisplayListener(turned, null)
        allowed = granted()
        setContent {
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                allowed = granted()
                if (allowed && shown) filmer.start()
            }
            LaunchedEffect(Unit) { if (!allowed && savedInstanceState == null) ask.launch(WANTED) }
            @OptIn(ExperimentalComposeUiApi::class)
            Box(Modifier.fillMaxSize().background(Color.Black).semantics { testTagsAsResourceId = true }) {
                if (allowed) FilmTest(filmer, ::film) else Button("Allow the camera and microphone", "film-allow", Modifier.align(Alignment.Center)) { ask.launch(WANTED) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        shown = true
        if (allowed) filmer.start()
    }

    override fun onStop() {
        shown = false
        filmer.stop()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        super.onStop()
    }

    override fun onDestroy() {
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(turned)
        filmer.release()
        super.onDestroy()
    }

    private fun granted() = WANTED.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun readTurn() {
        if (!filmer.state.value.filming) filmer.picture.rotation = display?.rotation ?: 0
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilmTest(filmer: Filmer, film: () -> Unit) {
    val state by filmer.state.collectAsState()
    val choice = state.choice
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val busy = state.filming || state.ending
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { context ->
                SurfaceView(context).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {}
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = filmer.picture.setScreen(holder.surface, width, height)
                        override fun surfaceDestroyed(holder: SurfaceHolder) = filmer.picture.setScreen(null, 0, 0)
                    })
                }
            },
            modifier = Modifier.align(Alignment.Center).aspectRatio(if (wide) 16f / 9 else 9f / 16),
        )
        Column(Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(12.dp).widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val time = "%d:%02d".format(state.seconds / 60, state.seconds % 60)
            Note(if (state.filming) "Filming $time · nothing is sent" else "Camera test · nothing is sent", "film-time")
            if (state.camera.isNotEmpty()) Note(state.camera, "film-camera")
            if (state.filming && state.numbers.isNotEmpty()) Note(state.numbers, "film-numbers")
            if (!state.filming && state.message.isNotEmpty()) Note(state.message, "film-message")
        }
        Column(
            Modifier.align(if (wide) Alignment.BottomEnd else Alignment.BottomCenter).safeDrawingPadding().padding(12.dp).widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.zooms.forEach { z ->
                    Choice(if (z == z.toInt().toFloat()) "${z.toInt()}×" else "$z×", "film-zoom-$z", choice.zoom == z) { filmer.choose(choice.copy(zoom = z)) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5_000_000 to "Live 5 Mbit/s", 3_000_000 to "3", 1_500_000 to "1.5").forEach { (rate, words) ->
                    Choice(words, "film-live-$rate", choice.liveBitrate == rate) { filmer.choose(choice.copy(liveBitrate = rate)) }
                }
                Choice("Colour lock", "film-colour-lock", choice.colourLock) { filmer.choose(choice.copy(colourLock = !choice.colourLock)) }
            }
            if (!busy) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("HDR", "film-hdr", choice.hdr) { filmer.choose(choice.copy(hdr = !choice.hdr)) }
                    if (choice.hdr) Choice("Live HDR", "film-live-hdr", choice.liveHdr) { filmer.choose(choice.copy(liveHdr = !choice.liveHdr)) }
                    listOf(30, 60).forEach { fps -> Choice("$fps a second", "film-fps-$fps", choice.fps == fps) { filmer.choose(choice.copy(fps = fps)) } }
                }
            }
            if (!busy) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 30, 50, 80).forEach { rate ->
                        Choice(if (rate == 10) "Original 10 Mbit/s" else "$rate", "film-original-$rate", choice.originalBitrate == rate * 1_000_000) { filmer.choose(choice.copy(originalBitrate = rate * 1_000_000)) }
                    }
                }
            }
            when {
                state.ending -> Note("Saving…", "film-saving")
                state.filming -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.takesPictures) Button(if (state.pictures == 0) "Take a picture" else "Take a picture (${state.pictures} saved)", "film-picture") { filmer.takePicture() }
                    Button("Stop", "film-stop", ground = Color(0xFFC43C3C), press = film)
                }
                state.ready -> Button("Film", "film-start", press = film)
                else -> Note("Opening the camera…", "film-opening")
            }
        }
    }
}

@Composable
private fun Note(words: String, tag: String) = Text(
    words, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp,
    modifier = Modifier.testTag(tag).clip(RoundedCornerShape(10.dp)).background(Color(0xB3000000)).padding(horizontal = 10.dp, vertical = 6.dp),
)

@Composable
private fun Choice(words: String, tag: String, on: Boolean, press: () -> Unit) = Button(words, tag, ground = if (on) Color.White else Color(0xB3000000), ink = if (on) Color.Black else Color.White, press = press)

@Composable
private fun Button(words: String, tag: String, modifier: Modifier = Modifier, ground: Color = Color.White, ink: Color = if (ground == Color.White) Color.Black else Color.White, press: () -> Unit) = Box(
    modifier.testTag(tag).clip(RoundedCornerShape(24.dp)).background(ground).clickable(onClick = press).heightIn(min = 48.dp).padding(horizontal = 18.dp),
    contentAlignment = Alignment.Center,
) { Text(words, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
