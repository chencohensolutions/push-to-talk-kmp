package com.chencohen.ptt.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.chencohen.ptt.R
import com.chencohen.ptt.calls.CallGrid
import com.chencohen.ptt.talk.RoomView
import com.chencohen.ptt.talk.live.VideoView
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType

/**
 * Someone's video through the talk room, as [mode] shows it in this box (VideoView): laid out whole and centred, then
 * scaled and moved there (gliding to each new place), with a blurred copy of it behind while it is Fit. In Face the
 * face is looked for here, twice a second. The part shown is told to them ([talker], "user.device", in [chat]) through
 * the room, when it changes and every RoomView.EVERY_MS, so their own picture can show it.
 */
@Composable
internal fun FramedVideo(
    chat: String,
    talker: String,
    live: com.chencohen.ptt.talk.LiveTalkVideo.Live,
    mode: VideoView.Mode,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val renderer = remember(live.track) {
        io.livekit.android.renderer.TextureViewRenderer(context).also {
            com.chencohen.ptt.talk.LiveTalkVideo.initRenderer(it)
            it.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        }
    }
    DisposableEffect(live.track) {
        live.track.addRenderer(renderer)
        onDispose {
            // The track may be gone by now (a box keeps its last picture while it slides away).
            runCatching { live.track.removeRenderer(renderer) }
            renderer.release()
        }
    }
    val aspect = live.aspect.takeIf { it > 0.1f } ?: 0.75f
    val face = followedFace(mode == VideoView.Mode.FACE, renderer)
    BoxWithConstraints(modifier.clipToBounds().background(FullGround), contentAlignment = Alignment.Center) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        if (w <= 0f || h <= 0f) return@BoxWithConstraints
        val target = VideoView.place(w, h, aspect, mode, face)
        var now by remember { mutableStateOf<CallGrid.Placement?>(null) }
        val targetNow by rememberUpdatedState(target)
        LaunchedEffect(Unit) {
            var last = 0L
            while (true) {
                androidx.compose.runtime.withFrameNanos { t ->
                    val dt = if (last == 0L) 0f else (t - last) / 1_000_000f
                    last = t
                    val was = now
                    // A glide of about a quarter of a second (FaceHints' easing for a face found here).
                    now = if (was == null || dt <= 0f) targetNow else VideoView.ease(was, targetNow, com.chencohen.ptt.calls.FaceHints.ease(dt, false))
                }
            }
        }
        // What it shows, to them: where it is going (not each frame of the glide).
        val seenNow by rememberUpdatedState(VideoView.seen(w, h, aspect, target))
        LaunchedEffect(chat, talker) {
            var told: RoomView.Seen? = null
            var toldAt = 0L
            while (true) {
                val s = seenNow
                val t = System.currentTimeMillis()
                if (s.differs(told) || t - toldAt >= RoomView.EVERY_MS) {
                    com.chencohen.ptt.showView(context.applicationContext, chat, talker, s)
                    told = s
                    toldAt = t
                }
                kotlinx.coroutines.delay(250)
            }
        }
        if (mode == VideoView.Mode.FIT && android.os.Build.VERSION.SDK_INT >= 31) BlurredCopy(live)
        val (cw, ch) = CallGrid.content(w, h, aspect, false)
        val density = LocalDensity.current
        Box(
            Modifier.requiredSize(with(density) { cw.toDp() }, with(density) { ch.toDp() }).graphicsLayer {
                val n = now ?: target
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = n.scale
                scaleY = n.scale
                translationX = n.x
                translationY = n.y
            },
        ) { AndroidView(factory = { renderer }, modifier = Modifier.fillMaxSize()) }
    }
}

/** Fit's background: the same video, filling and blurred, darkened, so the room around the picture isn't empty. */
@Composable
private fun BlurredCopy(live: com.chencohen.ptt.talk.LiveTalkVideo.Live) {
    val context = LocalContext.current
    val renderer = remember(live.track) {
        io.livekit.android.renderer.TextureViewRenderer(context).also {
            com.chencohen.ptt.talk.LiveTalkVideo.initRenderer(it)
            it.setScalingType(livekit.org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        }
    }
    DisposableEffect(live.track) {
        live.track.addRenderer(renderer)
        onDispose {
            runCatching { live.track.removeRenderer(renderer) }
            renderer.release()
        }
    }
    Box(Modifier.fillMaxSize().blur(28.dp)) { AndroidView(factory = { renderer }, modifier = Modifier.fillMaxSize()) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
}

/** The face in [renderer]'s picture while [on]: looked for twice a second, gone 1.5 s after it was last seen. */
@Composable
private fun followedFace(on: Boolean, renderer: android.view.TextureView): CallGrid.Face? {
    var face by remember { mutableStateOf<CallGrid.Face?>(null) }
    var seenAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    DisposableEffect(on, renderer) {
        if (!on) {
            face = null
            return@DisposableEffect onDispose {}
        }
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val finder = com.chencohen.ptt.calls.FaceFinder("CallFollow", 500) { found ->
            main.post {
                if (found != null) {
                    face = CallGrid.Face(found.centerX(), found.centerY(), found.width(), found.height())
                    seenAt = android.os.SystemClock.elapsedRealtime()
                }
            }
        }
        val look = object : Runnable {
            override fun run() {
                val v = renderer
                if (v.isAvailable && v.width > 0 && v.height > 0 && finder.due()) {
                    val bw = 240
                    val bh = (bw * v.height / v.width).coerceAtLeast(2)
                    val bitmap = runCatching { v.getBitmap(bw, bh) }.getOrNull()
                    if (bitmap != null) finder.offerBitmap(bitmap, 0) else finder.offerNothing()
                }
                if (face != null && com.chencohen.ptt.calls.FaceHints.lost(seenAt, android.os.SystemClock.elapsedRealtime())) face = null
                main.postDelayed(this, 500)
            }
        }
        main.post(look)
        onDispose {
            main.removeCallbacks(look)
            finder.close()
        }
    }
    return face
}

/** The chip on a video in full screen: how it shows ([mode]), a tap for the next. Words beside the icon when [words]. */
@Composable
internal fun ViewChip(mode: VideoView.Mode, words: Boolean, onTap: () -> Unit, modifier: Modifier = Modifier, tag: String = "call-view") {
    val label = stringResource(
        when (mode) {
            VideoView.Mode.FACE -> R.string.call_view_face
            VideoView.Mode.FILL -> R.string.call_view_fill
            VideoView.Mode.FIT -> R.string.call_view_fit
        },
    )
    val icon = when (mode) {
        VideoView.Mode.FACE -> LibraryIcons.Person
        VideoView.Mode.FILL -> LibraryIcons.Crop
        VideoView.Mode.FIT -> LibraryIcons.Expand
    }
    // Teal while it follows the face (live), dark for Fill and Fit.
    val following = mode == VideoView.Mode.FACE
    val words2 = stringResource(R.string.call_view_change, label)
    Row(
        modifier
            .background(if (following) com.chencohen.ptt.ui.style.LibraryColors.LiveChip else Color(0x99000000), CircleShape)
            .clickable(onClick = onTap)
            .semantics { contentDescription = words2 }
            .testTag(tag)
            .padding(horizontal = if (words) 10.dp else 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val ink = if (following) com.chencohen.ptt.ui.style.LibraryColors.OnLiveChip else Color.White
        Icon(icon, null, tint = ink, modifier = Modifier.size(16.dp))
        if (words) Text(label, color = ink, style = LibraryType.Tiny)
    }
}

/**
 * The lines on my own picture in full screen ([box]: the small window, or the grown one): with [everyone] false one
 * white line round what everybody sees of me, the rest dimmed; with [everyone] each person's part in their colour,
 * their name on it, and who sees my whole picture said under. [told]: what each one shows (RoomViews), in shares of
 * my picture as it goes out (mirrored here, as my preview is). The window shows my picture cropped to its shape
 * ([windowAspect]), so the parts are placed through that crop.
 */
@Composable
internal fun SeenLines(
    told: List<com.chencohen.ptt.talk.RoomViews.Told>,
    windowAspect: Float,
    everyone: Boolean,
    nameOf: (String) -> String,
    colourOf: (String) -> Color,
    modifier: Modifier = Modifier,
) {
    if (told.isEmpty()) return
    val parts = told.filter { !it.seen.whole }
    val aspect = told.first().seen.aspect
    // The window crops my picture (aspect) to its own shape: the share of the picture it shows, centred.
    val (shownW, shownH) = CallGrid.cropShare(aspect, windowAspect)
    fun rect(s: RoomView.Seen, size: Size): Rect {
        val m = VideoView.mirrored(s)
        fun x(v: Float) = ((v - (1f - shownW) / 2) / shownW * size.width).coerceIn(0f, size.width)
        fun y(v: Float) = ((v - (1f - shownH) / 2) / shownH * size.height).coerceIn(0f, size.height)
        return Rect(x(m.left), y(m.top), x(m.right), y(m.bottom))
    }
    val common = VideoView.common(told.map { it.seen })
    Box(
        modifier.drawWithContent {
            drawContent()
            val stroke = 1.5.dp.toPx()
            if (!everyone) {
                val c = common ?: return@drawWithContent
                if (c.whole) return@drawWithContent
                val r = rect(c, size)
                val dim = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero, size))
                    addRect(r)
                }
                drawPath(dim, Color.Black.copy(alpha = 0.45f))
                drawRect(Color.White, r.topLeft, r.size, style = Stroke(stroke))
            } else {
                parts.forEach { t ->
                    val r = rect(t.seen, size)
                    drawRect(colourOf(t.viewer), r.topLeft, r.size, style = Stroke(stroke * 1.4f))
                }
            }
        },
    ) {
        if (everyone) {
            // Each one's name on the top of their line.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                val density = LocalDensity.current
                parts.forEach { t ->
                    val r = rect(t.seen, size)
                    Text(
                        nameOf(t.viewer), color = Color.White, style = LibraryType.Tiny, maxLines = 1,
                        modifier = Modifier.padding(start = with(density) { r.left.toDp() } + 3.dp, top = with(density) { r.top.toDp() } + 3.dp)
                            .background(colourOf(t.viewer), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                    )
                }
                val whole = told.filter { it.seen.whole }.map { stringResource(R.string.call_seen_whole, nameOf(it.viewer)) }
                if (whole.isNotEmpty()) {
                    Text(
                        whole.joinToString("\n"),
                        color = Color.White, style = LibraryType.Tiny,
                        modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}
