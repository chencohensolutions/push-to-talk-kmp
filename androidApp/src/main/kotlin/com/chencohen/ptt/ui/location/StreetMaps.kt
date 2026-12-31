package com.chencohen.ptt.ui.location

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chencohen.ptt.location.MapCamera
import com.chencohen.ptt.location.MapSight
import com.chencohen.ptt.location.MapStyle
import com.chencohen.ptt.location.PlacesMap
import com.chencohen.ptt.location.Streets
import com.chencohen.ptt.messagingState
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryShapes
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.log.Logger
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.snapshotter.MapSnapshot
import org.maplibre.android.snapshotter.MapSnapshotter
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * The streets under Talk's maps (2026-12-31, hen: "there is no map, integrate open street map"; docs/screens/location.md,
 * "Streets"): OpenStreetMap's pictures, drawn by MapLibre and moved by the shared PlacesMap alone. Faces, circles, paths and
 * all else are Talk's own, over them (PlacesDrawing). What is asked for and how it looks: the shared logic's (MapStyle, Streets).
 */

/** For `adb logcat -s TalkMap`: whether the streets came. It never says where. */
private const val TAG = "TalkMap"

/** MapLibre made ready, once, by the first map with streets. */
private object StreetMaps {
    private var ready: Boolean? = null

    /** False: it can't run here, and maps stay without streets. On the main thread. */
    fun ready(context: Context): Boolean = ready ?: runCatching {
        // Its own log would say which tiles, so where: none of it.
        Logger.setVerbosity(Logger.NONE)
        // First: the two calls after it throw until MapLibre has started.
        MapLibre.getInstance(context.applicationContext)
        HttpRequestUtil.setLogEnabled(false)
        HttpRequestUtil.setOkHttpClient(client(context))
        true
    }.getOrElse {
        Log.w(TAG, "no streets: MapLibre didn't start", it)
        false
    }.also { ready = it }

    /**
     * What fetches the pictures: a plain client with the system's trust, never the one with this phone's certificate for our
     * server. It names the app, as the tile policy asks, and asks nothing of any other host.
     */
    private fun client(context: Context): OkHttpClient {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        val agent = MapStyle.userAgent(version)
        val host = MapStyle.host()
        return OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 6 })
            .addInterceptor { chain ->
                val request = chain.request()
                if (request.url.host != host) throw IOException("not a street map's host")
                chain.proceed(request.newBuilder().header("User-Agent", agent).removeHeader("Referer").build())
            }
            .build()
    }
}

private fun MapCamera.position(): CameraPosition = CameraPosition.Builder().target(LatLng(latitude, longitude)).zoom(zoom).tilt(0.0).bearing(0.0).build()

/** Settings › Privacy › Street maps. */
@Composable
internal fun streetsOn(): Boolean {
    val context = LocalContext.current
    val state = remember(context) { messagingState(context) }
    val on by remember(state) { state.map { it.talkSettings.streetMaps }.distinctUntilChanged() }.collectAsState(remember(state) { state.value.talkSettings.streetMaps })
    return on
}

/** Live streets under a map ([map]); transparent where a picture hasn't come. [later]: what is on screen first is drawn first. */
@Composable
internal fun LiveStreets(map: PlacesMap, dark: Boolean, later: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val camera = Streets.camera(true, map, LocalDensity.current.density) ?: return
    if (!remember { StreetMaps.ready(context) }) return
    var now by remember { mutableStateOf(!later) }
    LaunchedEffect(Unit) {
        if (!now) delay(350)
        now = true
    }
    if (!now) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    Box(modifier.testTag("location-map-streets")) {
        AndroidView(
            factory = { StreetView(it, lifecycle, camera, dark) },
            modifier = Modifier.fillMaxSize(),
            update = { it.show(camera, dark) },
            onRelease = { it.close() },
        )
    }
}

private fun options(context: Context, camera: MapCamera): MapLibreMapOptions = MapLibreMapOptions.createFromAttributes(context)
    .camera(camera.position())
    // Drawn as any view, so it folds and fades with the strip; clear until its first picture, over Talk's own grid.
    .textureMode(true).translucentTextureSurface(true).foregroundLoadColor(android.graphics.Color.TRANSPARENT)
    // The credit is Talk's own (StreetCredit); no compass, as north is up.
    .compassEnabled(false).logoEnabled(false).attributionEnabled(false)
    // Fingers are Talk's (MapHand).
    .rotateGesturesEnabled(false).tiltGesturesEnabled(false).scrollGesturesEnabled(false).zoomGesturesEnabled(false)
    .doubleTapGesturesEnabled(false).quickZoomGesturesEnabled(false)
    // Only what is on screen is asked for.
    .setPrefetchesTiles(false)

/** MapLibre's view, following the screen's [lifecycle] by itself until [close]; it takes no touch. */
@SuppressLint("ViewConstructor")
private class StreetView(context: Context, private val lifecycle: Lifecycle, private var camera: MapCamera, private var dark: Boolean) :
    MapView(context, options(context, camera)), LifecycleEventObserver {
    private var map: MapLibreMap? = null
    private var started = false
    private var resumed = false
    private var closed = false

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        onCreate(null)
        addOnDidFailLoadingMapListener { Log.w(TAG, "streets failed to load") }
        getMapAsync { ready ->
            map = ready
            isClickable = false
            isLongClickable = false
            isFocusable = false
            style(ready)
            ready.moveCamera(CameraUpdateFactory.newCameraPosition(camera.position()))
        }
        // It is told at once of all that has happened up to now.
        lifecycle.addObserver(this)
    }

    private fun style(map: MapLibreMap) = map.setStyle(Style.Builder().fromJson(MapStyle.json(MapStyle.TILES, dark))) { Log.i(TAG, "streets loaded") }

    /** The same as the map over it, at once: it has no moves of its own. */
    fun show(next: MapCamera, nextDark: Boolean) {
        if (closed) return
        if (next != camera) {
            camera = next
            map?.moveCamera(CameraUpdateFactory.newCameraPosition(next.position()))
        }
        if (nextDark != dark) {
            dark = nextDark
            map?.let(::style)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (closed) return
        when (event) {
            Lifecycle.Event.ON_START -> { started = true; onStart() }
            Lifecycle.Event.ON_RESUME -> { resumed = true; onResume() }
            Lifecycle.Event.ON_PAUSE -> { resumed = false; onPause() }
            Lifecycle.Event.ON_STOP -> { started = false; onStop() }
            Lifecycle.Event.ON_DESTROY -> close()
            else -> Unit
        }
    }

    /** It leaves the screen for good. */
    fun close() {
        if (closed) return
        closed = true
        map = null
        lifecycle.removeObserver(this)
        if (resumed) onPause()
        if (started) onStop()
        onDestroy()
    }
}

// --- In a bubble ----------------------------------------------------------------------------------------------------

/** A picture of streets, and what it looks at (in points of the screen, as PlacesMap's). */
private class StreetPicture(val image: ImageBitmap, val view: MapSight, val bytes: Int)

/** The bubbles' pictures: a chat's list can't hold a live map for each. Made one at a time, kept in memory only. */
private object StreetPictures {
    private val kept = object : LruCache<String, StreetPicture>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: StreetPicture): Int = value.bytes
    }
    private val one = Mutex()

    /** Held here while it works: MapLibre itself holds it only weakly. */
    private var working: MapSnapshotter? = null

    fun kept(key: String): StreetPicture? = kept[key]

    /** On the main thread. Null: it failed, or took too long (no network). */
    suspend fun make(context: Context, key: String, view: MapSight, camera: MapCamera, width: Int, height: Int, density: Float, dark: Boolean): StreetPicture? = one.withLock {
        kept[key] ?: withTimeoutOrNull(15_000) { shot(context, camera, width, height, density, dark) }?.let { bitmap ->
            StreetPicture(bitmap.asImageBitmap(), view, bitmap.allocationByteCount).also { kept.put(key, it) }
        }.also { if (it == null) Log.w(TAG, "a bubble's streets failed") else Log.i(TAG, "a bubble's streets loaded") }
    }

    private suspend fun shot(context: Context, camera: MapCamera, width: Int, height: Int, density: Float, dark: Boolean): Bitmap? = suspendCancellableCoroutine { waiting ->
        // Its size is in dp, and the picture that many times the density.
        val snapper = Snapper(
            context,
            MapSnapshotter.Options(width, height).withPixelRatio(density).withCameraPosition(camera.position())
                .withStyleBuilder(Style.Builder().fromJson(MapStyle.json(MapStyle.TILES, dark))).withLogo(false).withAttribution(false),
        )
        working = snapper
        waiting.invokeOnCancellation {
            Handler(Looper.getMainLooper()).post {
                snapper.cancel()
                if (working === snapper) working = null
            }
        }
        snapper.start(
            { shot ->
                working = null
                if (waiting.isActive) waiting.resume(shot.bitmap)
            },
            {
                working = null
                if (waiting.isActive) waiting.resume(null)
            },
        )
    }

    /** Without MapLibre's own words and logo on the picture: the credit is Talk's (StreetCredit). */
    private class Snapper(context: Context, options: Options) : MapSnapshotter(context, options) {
        override fun addOverlay(mapSnapshot: MapSnapshot) = Unit
    }
}

/**
 * The streets under a bubble's small map: one picture, drawn where its ground is as the map moves over it, and made anew once
 * the map has moved further, at most every 5 s. Until there is one, or without a network, the grid under it shows. [shown]: there is one, which needs its credit.
 */
@Composable
internal fun PicturedStreets(map: PlacesMap, width: Dp, height: Dp, dark: Boolean, modifier: Modifier, shown: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val wide = ceil(width.value).toInt() + 2 * Streets.SPARE
    val high = ceil(height.value).toInt() + 2 * Streets.SPARE
    val now by rememberUpdatedState(map)
    var picture by remember(dark, wide, high) { mutableStateOf(Streets.camera(true, map, density)?.let { StreetPictures.kept(Streets.key(it, wide, high, dark)) }) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(dark, wide, high, density, lifecycle) {
        var asked: Long? = null
        // Nothing is asked for with the app off the screen.
        lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged().collectLatest { onScreen ->
            if (onScreen) snapshotFlow { now.view }.conflate().collect {
                while (Streets.stale(picture?.view, now.view, density)) {
                    delay(Streets.wait(asked?.let { SystemClock.elapsedRealtime() - it }))
                    val view = now.view
                    val camera = Streets.camera(true, now, density) ?: break
                    asked = SystemClock.elapsedRealtime()
                    val made = if (StreetMaps.ready(context)) StreetPictures.make(context, Streets.key(camera, wide, high, dark), view, camera, wide, high, density, dark) else null
                    if (made != null) picture = made else delay(Streets.RETRY_MS)
                }
            }
        }
    }
    val drawn = picture ?: return
    Canvas(modifier.testTag("location-bubble-streets")) {
        val grown = map.sight.world / drawn.view.world
        val middle = map.on(drawn.view.x, drawn.view.y)
        val w = drawn.image.width * grown
        val h = drawn.image.height * grown
        drawImage(
            drawn.image, dstOffset = IntOffset((middle.x - w / 2).roundToInt(), (middle.y - h / 2).roundToInt()),
            dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
        )
    }
    SideEffect(shown)
}

/** "© OpenStreetMap", on every map with streets, over all else on it; [open]: a tap opens its page. */
@Composable
internal fun StreetCredit(modifier: Modifier, open: (() -> Unit)? = null) {
    Text(
        MapStyle.CREDIT, color = LibraryColors.OnBackground.copy(alpha = 0.8f), style = LibraryType.Tiny.copy(fontSize = 9.sp, lineHeight = 12.sp), maxLines = 1,
        modifier = modifier.testTag("location-map-credit").clip(LibraryShapes.Pill)
            .then(if (open != null) Modifier.clickable(role = Role.Button, onClick = open) else Modifier)
            .background(LibraryColors.Background.copy(alpha = 0.7f)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}
