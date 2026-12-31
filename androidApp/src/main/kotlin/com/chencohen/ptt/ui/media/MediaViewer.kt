package com.chencohen.ptt.ui.media

import com.chencohen.ptt.messaging.shownAt
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.chencohen.ptt.R
import com.chencohen.ptt.media.GallerySave
import com.chencohen.ptt.media.OriginalState
import com.chencohen.ptt.media.ChatShape
import com.chencohen.ptt.media.PictureGroups
import com.chencohen.ptt.media.ViewerQuality
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.ChatRow
import com.chencohen.ptt.messaging.MediaKind
import androidx.compose.ui.draw.drawBehind
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.style.LibraryIcons
import com.chencohen.ptt.ui.style.LibraryType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * A shared item full screen (2026-11-28, hen; docs/screens/viewer.md): the preview at once, and the untouched original
 * fetched quietly from the phone that shared it, with a small pill saying how far it got and ✕ to stop. A picture
 * switches to the original when it is here; a video plays the original; a file opens in an app that reads it.
 * Several items in one message: swipe between them.
 */
@Composable
internal fun MediaViewer(
    message: TextMessage,
    startItem: String,
    sender: String,
    originals: Map<String, OriginalState>,
    preview: suspend (messageId: String, itemId: String) -> ByteArray?,
    open: (messageId: String, itemId: String) -> Unit,
    cancel: (messageId: String, itemId: String) -> Unit,
    /** Where the item is kept, here and on the others' phones (Info). */
    keeping: suspend (messageId: String, itemId: String) -> com.chencohen.ptt.media.MediaKeeping?,
    /** What the server has of the item, part by part (Info, "On the server"). */
    serverParts: suspend (messageId: String, itemId: String) -> List<com.chencohen.ptt.media.ServerPart>,
    back: () -> Unit,
    /** My own picture's composition changed after it was sent (2026-11-28, hen); null: not mine. */
    crop: ((itemId: String) -> Unit)? = null,
    /** An original video read from the server as it plays (OriginalState.Streaming). */
    stream: (messageId: String, itemId: String, position: Long) -> com.chencohen.ptt.media.OriginalStream? = { _, _, _ -> null },
    /** Keeps a video's preview clip on this phone, read in pieces (asking the sharer again if the server let it go). */
    fetchClip: suspend (messageId: String, itemId: String) -> Boolean = { _, _ -> false },
    /** A video's preview clip read from a byte on as it plays, through the viewer's video cache (2026-12-11, hen). */
    streamClip: (messageId: String, itemId: String, position: Long) -> com.chencohen.ptt.media.OriginalStream? = { _, _, _ -> null },
    /** Settings › Storage › Get original videos at once: else a video's original comes only from its Original button. */
    videosAtOnce: Boolean = true,
    /** Whether an item's original is on the server, as this phone knows: else its button asks the sharer (2026-12-06). */
    onServer: (messageId: String, itemId: String) -> Boolean = { _, _ -> true },
    /** Push over someone's film while it is live (FilmPush), with the controls or without them; null: none. */
    push: (@Composable (shown: Boolean) -> Unit)? = null,
    /** The comments and who pushes, over a film while it is live (FilmWatch): only over the chat it is in. */
    comments: Boolean = false,
    /** My message: this picture shows first among those taken close to it, for everyone (PictureGroups); null: not mine. */
    showFirst: ((itemId: String) -> Unit)? = null,
    /** My message: this one is a square in the chat, or whole, for everyone (ChatShape); null: not mine. */
    setSquare: ((itemId: String, square: Boolean) -> Unit)? = null,
) {
    VideoAutoplay.Covered()
    val media = message.media ?: return back()
    val items = media.items.filter { it.kind == MediaKind.IMAGE || it.kind == MediaKind.VIDEO || it.id == startItem }
    val pager = rememberPagerState(initialPage = items.indexOfFirst { it.id == startItem }.coerceAtLeast(0)) { items.size }
    // Out of the picture's place in the chat and back into it (2026-11-28, hen: "seamless transition between chat and
    // the image"): the picture moves and grows from where it lies in the chat to the screen as the black comes up,
    // in one move; closing, the same back to where it lies then.
    val shown = remember { androidx.compose.animation.core.Animatable(if (pictureBounds["${message.id}/$startItem"] != null) 0f else 1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val ease = androidx.compose.animation.core.FastOutSlowInEasing
    // How far each cropped picture has opened out to the whole original (0: its crop), once the original is drawn.
    val unfolds = remember { mutableMapOf<String, androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>>() }
    fun unfoldOf(id: String) = unfolds.getOrPut(id) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        // It starts moving at once (2026-11-28, hen: "try to start the animation instantly while waiting to load the
        // original image"): a cropped picture heads for its crop, and as soon as its original is decoded (often within
        // this move, for mine) it heads for the whole picture instead, the two moves blending into one.
        shown.animateTo(1f, androidx.compose.animation.core.tween(300, easing = ease))
    }
    // The reel of small ones at the bottom goes with a finger on the big picture, and glides after a tap on a small one. A file isn't in it.
    val fileAt = androidx.compose.runtime.rememberUpdatedState(items.indexOfFirst { it.kind == MediaKind.FILE })
    val reel = remember(pager) { ReelPlace(pager) { fileAt.value } }
    // While a finger moves the reel, and until it rests, the pictures only pass (2026-12-31, hen: "the images should change while
    // swiping the reel"): no original is asked for or decoded, and no video gets a player; the one that played goes on until it is left.
    val passing = reel.byHand
    var rested by remember { androidx.compose.runtime.mutableIntStateOf(pager.currentPage) }
    LaunchedEffect(passing, pager.currentPage) { if (!passing) rested = pager.currentPage else if (pager.currentPage != rested) rested = -1 }
    // The chat under it turns its group to the picture shown here, so closing goes back into it.
    LaunchedEffect(pager.currentPage, passing) {
        if (passing) return@LaunchedEffect
        val now = items.getOrNull(pager.currentPage) ?: return@LaunchedEffect
        val together = PictureGroups.with(media.items, now.id) ?: return@LaunchedEffect
        TurnedPictures.turn(ChatRow.itemKey(message.id, media.items[together.first].id), now.id)
    }
    LaunchedEffect(reel) {
        pager.interactionSource.interactions.collect {
            if (it is androidx.compose.foundation.interaction.DragInteraction.Start) launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { reel.letGo() }
        }
    }
    // Each video page's player, for the controls of the one shown.
    val players = remember { androidx.compose.runtime.mutableStateMapOf<String, androidx.media3.common.Player>() }
    val clips = LocalClips.current
    val context = LocalContext.current
    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            val item = items.getOrNull(pager.currentPage)
            if (item != null && pictureBounds["${message.id}/${item.id}"] != null) shown.animateTo(0f, androidx.compose.animation.core.tween(260, easing = ease))
            // The video goes on in the chat as the same player.
            if (item?.kind == MediaKind.VIDEO) {
                val player = players[item.id] as? ExoPlayer
                when {
                    item.live == null -> player?.let { VideoHandOver.toBubble("${message.id}/${item.id}", it) }
                    player != null -> FilmPlays.goOn(context, filmKey(message, item), clips.film(message.id, item.id), player)
                    else -> FilmPlays.toBubble(filmKey(message, item))
                }
            }
            back()
        }
    }
    var info by remember { mutableStateOf(false) }
    BackHandler { if (info) info = false else close() }
    var box by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Each picture's zoom (Journal's, ViewerZoom.kt); one swiped away goes back to fitted.
    val zoomScope = androidx.compose.runtime.rememberCoroutineScope()
    val zooms = remember { mutableMapOf<String, PhotoZoom>() }
    fun zoomOf(id: String) = zooms.getOrPut(id) { PhotoZoom(zoomScope) }
    LaunchedEffect(pager.currentPage) { val now = items.getOrNull(pager.currentPage)?.id; zooms.forEach { (id, z) -> if (id != now) z.reset() } }
    // A picture always opens fitted (2026-11-28, hen, on Sharon's phone: "the image view screen doesn't zoom to fit
    // screen"): the zoom a picture was left at is no longer brought back.
    // A tap hides the bars and the system's, so the picture has the whole screen; another brings them back (as Journal).
    var chrome by remember { mutableStateOf(true) }
    // Sound on or off for all the videos (Journal's, 2026-12-11).
    var muted by remember { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(chrome) {
        val window = (view.context as? android.app.Activity)?.window
        val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chrome) bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) else bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
    val bar by androidx.compose.animation.core.animateFloatAsState(if (chrome) 1f else 0f, androidx.compose.animation.core.tween(200), label = "viewer bars")
    // A finger on the video's bar, and what the bars wait for before they hide.
    val seeking = rememberSeeking(items.getOrNull(pager.currentPage)?.id)
    var wayOpen by remember(pager.currentPage) { mutableStateOf(false) }
    var touches by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val zoomedNow = items.getOrNull(pager.currentPage)?.let { zooms[it.id]?.isZoomed } == true
    // The comments over a live film: a tap on the film sends them away too.
    val overFilm = remember { arrayOfNulls<com.chencohen.ptt.ui.film.FilmTalk>(1) }
    val p = shown.value
    // Every picture and video of the message, small (2026-12-31, hen: "when opening an image in a message show the strip of
    // every images or videos in the message"): at the bottom, or on a screen lying on its side a column at its end (Journal's).
    val all = items.filter { it.kind == MediaKind.IMAGE || it.kind == MediaKind.VIDEO }
    val side = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val pixels = androidx.compose.ui.platform.LocalDensity.current
    val statusTop = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(pixels)
    val navLow = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(pixels)
    // Zoomed in, a picture doesn't make room for the reel.
    val roomed by androidx.compose.animation.core.animateFloatAsState(if (zoomedNow) 0f else 1f, androidx.compose.animation.core.tween(200), label = "reel room")
    Box(Modifier.fillMaxSize().onGloballyPositioned { box = it.boundsInWindow() }.background(Color.Black.copy(alpha = p))) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { items[it].id }, userScrollEnabled = p >= 1f && !zoomedNow) { page ->
            val item = items[page]
            // Each item on screen is asked for: the original comes while the preview shows.
            // A video someone sent plays its preview, and its original comes on Original, unless Settings › Storage
            // says at once (2026-11-28, hen: "play video preview in video screen, add button to force requesting the
            // original video"). Mine, on this phone, opens as it is.
            // A live film's comes once the film is over and whole. One the reel only passes isn't asked for until it rests there.
            var wanted by remember(item.id) { mutableStateOf(!passing) }
            androidx.compose.runtime.SideEffect { if (!passing) wanted = true }
            LaunchedEffect(item.id, item.sha256.isEmpty(), wanted) { if (!wanted) return@LaunchedEffect; if (item.live != null && item.sha256.isEmpty()) return@LaunchedEffect; if (item.kind != MediaKind.VIDEO || videosAtOnce || message.outgoing || item.clip == null) open(message.id, item.id) }
            val current = page == pager.currentPage
            // While it flies, only the visible part of the picture's place in the chat shows, so a part scrolled out
            // under the header does not fly over it (2026-12-03, hen: a picture partly scrolled out opened from its
            // visible part only).
            Box(Modifier.fillMaxSize().graphicsLayer {
                val at = if (current) p else 1f
                val seen = pictureBounds["${message.id}/${item.id}"]?.visible
                val window = box
                if (seen == null || window == null || at >= 1f) {
                    clip = false
                    return@graphicsLayer
                }
                fun lerp(a: Float, b: Float) = a + (b - a) * at
                val l = lerp(seen.left - window.left, 0f)
                val t = lerp(seen.top - window.top, 0f)
                val r = lerp(seen.right - window.left, size.width)
                val b = lerp(seen.bottom - window.top, size.height)
                shape = object : androidx.compose.ui.graphics.Shape {
                    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
                        androidx.compose.ui.graphics.Outline.Rectangle(androidx.compose.ui.geometry.Rect(l, t, r, b))
                }
                clip = true
            }) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                val at = if (current) p else 1f
                val from = pictureBounds["${message.id}/${item.id}"]
                val window = box
                val crop = item.crop
                // The picture's place on screen when it fits.
                val ratio = if (item.width > 0 && item.height > 0) item.width.toFloat() / item.height else 1f
                val fitW = minOf(size.width, size.height * ratio)
                val fitH = fitW / ratio
                // It makes room for the reel while the bars are there, when it fits in what that leaves (Journal's); a live film
                // stays, as what is over it is placed by it.
                var asideX = 0f
                var asideY = 0f
                if (all.size > 1 && item.live == null && item.kind != MediaKind.FILE) {
                    val part = crop?.let { it.keptWidth.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE to it.kept.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE }
                    val filling = part?.let { (w, h) -> minOf(size.width / (fitW * w), size.height / (fitH * h)) } ?: 1f
                    val on = bar * roomed
                    if (side) {
                        val wide = maxOf(fitW, part?.let { filling * fitW * it.first } ?: 0f)
                        asideX = com.chencohen.ptt.media.PictureReel.aside(wide, size.width, 0f, REEL_SIDE.toPx()) * on * if (rtl) -1 else 1
                    } else {
                        val high = maxOf(fitH, part?.let { filling * fitH * it.second } ?: 0f)
                        asideY = com.chencohen.ptt.media.PictureReel.aside(high, size.height, statusTop + 64.dp.toPx(), navLow + (REEL_HIGH + 8.dp).toPx()) * on
                    }
                }
                // A cropped picture shows its kept part until the whole original is here, then opens out above and
                // below it (2026-11-28, hen: "make expanding animation when full image arrives"); [open] 0: the crop.
                fun clipTo(open: Float) {
                    if (crop == null || open >= 1f) {
                        clip = false
                        return
                    }
                    val top = crop.top.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE
                    val bottom = crop.bottom.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE
                    val left = crop.left.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE
                    val right = crop.right.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE
                    val boxTop = size.height / 2 - fitH / 2
                    val boxLeft = size.width / 2 - fitW / 2
                    val shownTop = boxTop + fitH * top * (1f - open)
                    val shownBottom = boxTop + fitH - fitH * bottom * (1f - open)
                    // Only a crop of the sides cuts them; else the picture keeps the screen's width.
                    val shownLeft = if (crop.left > 0 || crop.right > 0) boxLeft + fitW * left * (1f - open) else 0f
                    val shownRight = if (crop.left > 0 || crop.right > 0) boxLeft + fitW - fitW * right * (1f - open) else size.width
                    shape = object : androidx.compose.ui.graphics.Shape {
                        override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
                            androidx.compose.ui.graphics.Outline.Rectangle(androidx.compose.ui.geometry.Rect(shownLeft, shownTop, shownRight, shownBottom))
                    }
                    clip = true
                }
                val unfolded = if (crop == null) 1f else unfoldOf(item.id).value
                val chat = if (from != null && window != null && at < 1f) from.whole else null
                if (crop == null) {
                    if (chat == null) {
                        alpha = if (from == null && current) p else 1f
                        translationX = asideX
                        translationY = asideY
                        clip = false
                        return@graphicsLayer
                    }
                    val centre = androidx.compose.ui.geometry.Offset(window!!.left + size.width / 2, window.top + size.height / 2)
                    fun lerp(a: Float, b: Float) = a + (b - a) * at
                    scaleX = lerp(chat.width / fitW, 1f)
                    scaleY = lerp(chat.height / fitH, 1f)
                    translationX = lerp(chat.center.x - centre.x, asideX)
                    translationY = lerp(chat.center.y - centre.y, asideY)
                    clip = false
                    return@graphicsLayer
                }
                // A cropped picture (2026-11-28, hen): until the whole original is here, its kept part fills the
                // screen as it can; when the original comes, the picture opens out above and below while it fits to the
                // screen, in one move ("preferred as one move when the full image arrives"). Opening, its kept part
                // starts exactly where the chat shows it ("the transition should be seamless"); closing folds back.
                val top = crop.top.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE
                val kept = crop.kept.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE
                val keptShift = fitH * (top + kept / 2) - fitH / 2
                val across = crop.keptWidth.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE
                val keptShiftX = fitW * (crop.left.toFloat() / com.chencohen.ptt.messaging.CropContent.WHOLE + across / 2) - fitW / 2
                val cropScale = minOf(size.width / (fitW * across), size.height / (fitH * kept))
                // Where it rests now: its crop filling the screen, or the whole picture fitted, or between.
                val restScale = cropScale + (1f - cropScale) * unfolded
                val restY = asideY - cropScale * keptShift * (1f - unfolded)
                val restX = asideX - cropScale * keptShiftX * (1f - unfolded)
                if (chat == null) {
                    alpha = if (from == null && current) p else 1f
                    scaleX = restScale
                    scaleY = restScale
                    translationX = restX
                    translationY = restY
                    clipTo(unfolded)
                    return@graphicsLayer
                }
                val centre = androidx.compose.ui.geometry.Offset(window!!.left + size.width / 2, window.top + size.height / 2)
                fun lerp(a: Float, b: Float) = a + (b - a) * at
                val start = chat.width / (fitW * across)
                val scale = lerp(start, restScale)
                scaleX = scale
                scaleY = scale
                translationX = lerp(chat.center.x - centre.x - start * keptShiftX, restX)
                translationY = lerp(chat.center.y - centre.y - start * keptShift, restY)
                clipTo(minOf(at, unfolded))
            }) {
                ItemPage(message, item, originals["${message.id}/${item.id}"], preview, zoomOf(item.id), stream = stream, fetchClip = fetchClip, streamClip = streamClip, muted = muted, active = current && (!passing || page == rested), passed = !wanted, onPlayer = { player -> if (player != null) players[item.id] = player else players.remove(item.id) }, tap = { overFilm[0]?.let { t -> if (t.writing) { t.stopWriting(); return@ItemPage }; t.change { pictureTapped(it) } }; chrome = !chrome }, whole = {
                    zoomScope.launch {
                        unfoldOf(item.id).animateTo(1f, androidx.compose.animation.core.tween(300, easing = ease))
                    }
                })
            }
            }
        }
        val item = items.getOrNull(pager.currentPage)
        // The bars leave a playing video alone after 3 s (hen, 2026-12-22, the player's design A); not while a finger is on
        // the bar, it waits or stands, or something is open over it, and never for who hears the screen read out.
        val shownPlayer = item?.let { players[it.id] }
        val shownFilm = item?.takeIf { it.live != null && shownPlayer == null }?.let { FilmPlays.of(filmKey(message, it)) }
        LaunchedEffect(chrome, item?.id, shownPlayer, shownFilm, seeking.held, wayOpen, info, touches, passing) {
            if (passing || !chrome || seeking.held || wayOpen || info || shownPlayer == null && shownFilm == null) return@LaunchedEffect
            if (context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) return@LaunchedEffect
            var still = 0L
            while (still < BARS_MS) {
                kotlinx.coroutines.delay(250)
                val plays = shownPlayer?.isPlaying ?: (shownFilm?.let { it.playing && !it.ended && !it.loading && it.shown && !it.waiting } == true)
                still = if (plays) still + 250 else 0
            }
            chrome = false
        }
        // Preview or original, always said (2026-12-06, hen: "its not clear if i am viewing the preview or the original
        // file, how to download the original file").
        val quality = item?.let { ViewerQuality.of(it, originals["${message.id}/${it.id}"], message.outgoing, offerVideos = true, onServer = onServer(message.id, it.id)) }
        val getOriginal = { item?.let { open(message.id, it.id) }; Unit }
        val top by androidx.compose.animation.core.animateFloatAsState(if (seeking.held) 0f else 1f, androidx.compose.animation.core.tween(120), label = "viewer top")
        if (bar > 0f) Row(
            Modifier.fillMaxWidth().graphicsLayer { alpha = p * bar * top }.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent)))
                .statusBarsPadding().padding(start = 4.dp, end = if (side && all.size > 1) REEL_SIDE else 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = ::close), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Back, stringResource(R.string.media_back), tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(sender, color = Color.White, style = LibraryType.Body)
                val live = item?.live?.takeIf { it.endedAt == 0L }
                Text(if (live != null) stringResource(R.string.live_started, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(live.startedAt))) else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(message.shownAt)), color = Color(0xCCFFFFFF), style = LibraryType.Tiny)
                quality?.let { QualityChip(it, Modifier.padding(top = 4.dp)) }
            }
            if (items.size > 1) Text("${pager.currentPage + 1} / ${items.size}", color = Color.White, style = LibraryType.Tiny, modifier = Modifier.padding(end = 4.dp))
            // The main one of the pictures taken close together (2026-12-31, hen: "choose the main image that will be shown").
            val together = if (showFirst != null && item != null) PictureGroups.with(media.items, item.id) else null
            if (showFirst != null && item != null && together != null) {
                val main = media.items[together.main].id == item.id
                Box(Modifier.size(48.dp).clip(CircleShape).testTag("viewer-show-first").clickable(enabled = !main) { showFirst(item.id) }, contentAlignment = Alignment.Center) {
                    Icon(if (main) LibraryIcons.StarFilled else LibraryIcons.Star, stringResource(if (main) R.string.media_shows_first else R.string.media_show_first), tint = Color.White)
                }
            }
            // A square or whole in the chat (2026-12-31, hen: "make the auto crop to square in the center of the image optional"),
            // the draft's button without its word: the bar has no room for it.
            if (setSquare != null && item != null && ChatShape.canChoose(item)) {
                val square = ChatShape.isSquare(item, LocalSquares.current)
                Box(Modifier.size(48.dp).clip(CircleShape).testTag("viewer-square").clickable { setSquare(item.id, !square) }, contentAlignment = Alignment.Center) {
                    ShapePill(item, square, words = false)
                }
            }
            // Crop and focus (2026-11-28, hen: "edit the composition after message sent"), on anyone's picture in the chat
            // (2026-11-29, hen: "every user in the chat can edit the crop image of a message").
            if (item != null && crop != null && item.kind == MediaKind.IMAGE) Box(Modifier.size(48.dp).clip(CircleShape).clickable { crop(item.id) }, contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Crop, stringResource(R.string.media_crop), tint = if (item.crop != null) LibraryColors.Accent else Color.White)
            }
            // Share (2026-11-28, hen: "add also share button, preferably the original"): the original when it is here,
            // else the picture's preview; a video without its original asks for it first.
            if (item != null && (item.kind == MediaKind.IMAGE || item.kind == MediaKind.VIDEO)) {
                val context = LocalContext.current
                val here = originals["${message.id}/${item.id}"] as? OriginalState.Ready
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable {
                        scope.launch {
                            val bytes = if (here == null && item.kind == MediaKind.IMAGE) preview(message.id, item.id) else null
                            val ok = withContext(Dispatchers.IO) { shareItem(context, item, here, bytes) }
                            if (!ok) {
                                open(message.id, item.id)
                                android.widget.Toast.makeText(context, R.string.media_share_wait, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(LibraryIcons.Share, stringResource(R.string.media_share), tint = Color.White) }
            }
            // Save to Gallery (2026-12-24, hen: "add a button save to gallery near the share button"; before, only on a
            // received one whose original was here): the original, else the preview; teal while it is there, a tap again
            // takes the copy out.
            if (item != null && GallerySave.offered(item, originals["${message.id}/${item.id}"], message.outgoing)) {
                GalleryButton(message.id, item, originals["${message.id}/${item.id}"], preview, stream, streamClip, fetchClip)
            }
            // Info (2026-11-28, hen): the original's EXIF, what this phone keeps of it, and who holds what.
            if (item != null) Box(Modifier.size(48.dp).clip(CircleShape).clickable { info = true }, contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Info, stringResource(R.string.media_info), tint = Color.White)
            }
        }
        // The chip is part of the bars: a tap hides it with them (2026-12-07, hen).
        // Get the original is in Info only (2026-12-11, hen: "move the get the original button into the info details"):
        // the viewer shows how far an asked original got, with the bars.
        // Asked and waiting on their phone (2026-12-06): said, with Cancel, bars or not.
        val waiting = quality is ViewerQuality.Asked
        // A video's controls at the bottom, part of the bars: a tap on the video hides and shows them (Journal's).
        val videoPlayer = item?.let { players[it.id] }
        val film = item?.takeIf { it.live != null }
        val controls = (videoPlayer != null || film != null) && bar > 0f && !info
        val strip = all.size > 1 && bar > 0f && !info
        // The film's comments, the box to write one, and who pushes, over it while it is live (FilmWatch).
        val density = androidx.compose.ui.platform.LocalDensity.current.density
        val screen = box?.takeIf { comments && film?.live?.endedAt == 0L && it.width > 0 && it.height > 0 }
        val talk = if (film != null && screen != null) com.chencohen.ptt.ui.film.rememberFilmTalk(message.user, message.id, film.id) else null
        androidx.compose.runtime.SideEffect { overFilm[0] = talk }
        var lowPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        val low by androidx.compose.animation.core.animateFloatAsState(if (controls && chrome) lowPx / density else 0f, androidx.compose.animation.core.tween(200), label = "over the bars")
        val watch = if (film != null && screen != null) rememberWatchPlaces(screen.width / density, screen.height / density, shapeOf(film).takeIf { it > 0f } ?: (16f / 9), low) else null
        if (talk != null && film != null && watch != null && screen != null && p >= 1f && !info && !seeking.held && !wayOpen) {
            val folk = com.chencohen.ptt.ui.film.rememberFilmFolk(message.user)
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                FilmWatch(message, film, talk, folk, watch, screen.height / density) { talk.change { pictureTapped(it) }; chrome = !chrome }
            }
        }
        // Who pushes is over the film, my own picture over Push: the app's call at the top leaves them to it.
        if (talk != null && !info && !message.outgoing) androidx.compose.runtime.DisposableEffect(message.user) {
            com.chencohen.ptt.ui.film.OnFilm.watched = message.user
            onDispose { com.chencohen.ptt.ui.film.OnFilm.watched = null }
        }
        val lit = all.indexOfFirst { it.id == items.getOrNull(pager.targetPage)?.id }
        val showSmall = { at: Int ->
            touches++
            val to = items.indexOfFirst { it.id == all[at].id }
            // One beside it slides in; a farther one is there at once, or those between would be asked for as they pass.
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { reel.goTo(at) }
            scope.launch { if (kotlin.math.abs(to - pager.currentPage) == 1) pager.animateScrollToPage(to) else pager.scrollToPage(to) }
            Unit
        }
        // While a comment is written the keyboard has the bottom.
        val writing = talk?.writing == true
        // A finger on the bar has its picture where Push is.
        val pushShown = film?.live?.endedAt == 0L && !info && !seeking.held && !writing
        // Upright, Push ends the row under the film, and stays there with the comment's box.
        if (push != null && film != null && !message.outgoing && watch?.row == true) {
            Box(Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopRight).padding(top = (watch.write.centreY - 160).dp).size(156.dp, 200.dp).graphicsLayer { alpha = p }, contentAlignment = Alignment.BottomCenter) { push(pushShown) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { lowPx = it.height }.graphicsLayer { alpha = if (writing) 0f else 1f }) {
            if (push != null && film != null && !message.outgoing && watch?.row != true) {
                // Live, or over while I still talk: Push stays until I stop.
                Box(Modifier.graphicsLayer { alpha = p }) { push(pushShown && chrome) }
                if (!controls) Box(Modifier.navigationBarsPadding())
            }
            if (controls || strip && !side) Column(Modifier.fillMaxWidth().deckShade { p * bar }.navigationBarsPadding().padding(top = 16.dp, bottom = 8.dp, end = if (strip && side) REEL_SIDE else 0.dp)) {
            if (controls) Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                val state = originals["${message.id}/${item.id}"]
                val frames = rememberFrames(listOf(message.id, item.id, (state as? OriginalState.Ready)?.path, shownFilm)) { framesOf(context, message.id, item, state, shownFilm, streamClip) }
                val shape = shapeOf(item)
                val deck: @Composable (List<Long>) -> Unit = { marks ->
                    videoPlayer?.let { player ->
                        val now = videoNow(player, marks)
                        VideoDeck(
                            now, seeking,
                            toggle = { touches++; toggleVideo(player) },
                            seek = { touches++; player.seekTo((it * now.length).toLong()) },
                            skip = { by -> touches++; com.chencohen.ptt.media.SeekPicture.skip(player.currentPosition, by, now.length, going = false)?.let(player::seekTo) },
                            sound = !muted, turnSound = { touches++; muted = !muted }, frames = frames, shape = shape,
                        )
                    }
                }
                if (film != null) FilmBar(message, film, videoPlayer, seeking, frames, shape, opened = { wayOpen = it }, touched = { touches++ }, controls = deck)
                else deck(emptyList())
            }
            // While a finger is on the video's bar it is as faint as the deck's buttons.
            if (strip && !side) ViewerStrip(message, all, lit, reel, preview, Modifier.padding(top = if (controls) 8.dp else 0.dp).graphicsLayer { alpha = 0.3f + 0.7f * top }, show = showSmall)
            }
        }
        // Lying on its side: a column at the end, but for a live film being watched, whose comments and Push have that place.
        if (strip && side && (screen == null || passing)) Box(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().graphicsLayer { alpha = p * bar * (0.3f + 0.7f * top) }
                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(if (rtl) listOf(Color(0x99000000), Color.Transparent) else listOf(Color.Transparent, Color(0x99000000))))
                .statusBarsPadding().navigationBarsPadding(),
        ) { ViewerStrip(message, all, lit, reel, preview, side = true, show = showSmall) }
        if (item != null && (bar > 0f || waiting) && !info && film?.live?.endedAt != 0L) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = (if (film != null) 180.dp else if (videoPlayer != null) 140.dp else 24.dp) + if (strip && !side) (REEL_HIGH + 8.dp) * bar else 0.dp).graphicsLayer { alpha = p * if (waiting) 1f else bar }) {
                OriginalPill(item, originals["${message.id}/${item.id}"], again = getOriginal, cancel = { cancel(message.id, item.id) }, sender = sender)
            }
        }
        // Where the screen is on the whole picture while zoomed (Journal's minimap): part of the bars, so a tap hides and
        // shows it with them (2026-12-07, hen: "the minimap is part of the ui"), and with the bars hidden it shows for a
        // moment while the picture pans or zooms (hen: "i want to see the minimap briefly if i pan or zoom").
        val zoomHere = item?.let { zooms[it.id] }
        val small = zoomHere?.picture
        val part = if (zoomHere?.isZoomed == true) zoomHere.visibleRect(0f) else null
        var moving by remember(zoomHere) { mutableStateOf(false) }
        LaunchedEffect(zoomHere) {
            val z = zoomHere ?: return@LaunchedEffect
            var first = true
            androidx.compose.runtime.snapshotFlow { z.scale to z.offset }.collectLatest {
                if (first) { first = false; return@collectLatest }
                moving = true
                kotlinx.coroutines.delay(MINIMAP_LINGER_MILLIS)
                moving = false
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            small != null && part != null && (chrome || moving) && !info,
            Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 64.dp, end = 12.dp),
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
        ) {
            if (small != null && part != null) ZoomMinimap(small, part, sharp = zoomHere?.atOriginalQuality == true)
        }
        if (info && item != null) MediaInfoSheet(message, item, originals["${message.id}/${item.id}"], keeping, serverParts, preview = { if (item.kind == MediaKind.IMAGE) preview(message.id, item.id) else null }, quality = quality, getOriginal = getOriginal, sender = sender, close = { info = false })
    }
}

/** How long Save to Gallery waits for an original on its way before it saves the preview. */
private const val GALLERY_WAIT_MS = 10_000L

/** Save to Gallery on [item] ([GalleryCopy]): an arrow into a tray, turning while it saves, teal once it is there. */
@Composable
private fun GalleryButton(
    messageId: String,
    item: AttachmentContent,
    state: OriginalState?,
    preview: suspend (String, String) -> ByteArray?,
    stream: (String, String, Long) -> com.chencohen.ptt.media.OriginalStream?,
    streamClip: (String, String, Long) -> com.chencohen.ptt.media.OriginalStream?,
    fetchClip: suspend (String, String) -> Boolean,
) {
    val context = LocalContext.current
    val key = "$messageId/${item.id}"
    val busy = key in GalleryCopy.saving.collectAsStateWithLifecycle().value
    val there by produceState<GallerySave.Saved?>(null, key, busy) { if (!busy) value = withContext(Dispatchers.IO) { GalleryCopy.saved(context, key) } }
    val inGallery = there?.let { GallerySave.isSaved(it, item, state) } == true
    val now by androidx.compose.runtime.rememberUpdatedState(state)
    val label = stringResource(if (inGallery) R.string.media_gallery_hide else R.string.media_gallery_show)
    Box(
        Modifier.size(48.dp).clip(CircleShape).testTag("viewer-gallery").clickable(enabled = !busy && there != null, onClickLabel = label) {
            GalleryCopy.run(context, key) {
                val said = if (inGallery) {
                    GalleryCopy.remove(context, key)
                    R.string.media_gallery_hidden
                } else {
                    // An original on its way is worth a moment.
                    if (now?.busy == true) kotlinx.coroutines.withTimeoutOrNull(GALLERY_WAIT_MS) { androidx.compose.runtime.snapshotFlow { now }.first { it?.busy != true } }
                    val saved = GalleryCopy.save(
                        context, key, item, now, preview = { preview(messageId, item.id) }, original = { stream(messageId, item.id, 0) },
                        clip = { streamClip(messageId, item.id, 0) }, fetchClip = { fetchClip(messageId, item.id) },
                    )
                    when (saved) {
                        GallerySave.Saved.ORIGINAL -> R.string.media_gallery_shown
                        GallerySave.Saved.PREVIEW -> R.string.media_gallery_preview
                        GallerySave.Saved.NO -> R.string.media_gallery_failed
                    }
                }
                withContext(Dispatchers.Main) { android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_SHORT).show() }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
        else Icon(LibraryIcons.Download, label, tint = if (inGallery) LibraryColors.Accent else Color.White)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun ItemPage(
    message: TextMessage,
    item: AttachmentContent,
    state: OriginalState?,
    preview: suspend (String, String) -> ByteArray?,
    zoom: PhotoZoom,
    stream: (String, String, Long) -> com.chencohen.ptt.media.OriginalStream?,
    fetchClip: suspend (String, String) -> Boolean = { _, _ -> false },
    streamClip: (String, String, Long) -> com.chencohen.ptt.media.OriginalStream? = { _, _, _ -> null },
    muted: Boolean = false,
    /** The page shown: only it has a player (2026-12-11: two players' buffers ran the app out of memory). */
    active: Boolean = true,
    /** The reel only passes it so far: its small preview, nothing heavier. */
    passed: Boolean = false,
    onPlayer: (androidx.media3.common.Player?) -> Unit = {},
    tap: () -> Unit,
    whole: () -> Unit = {},
) {
    val context = LocalContext.current
    val ready = state as? OriginalState.Ready
    // The picture the chat drew, at once (so it is there as it flies in), else the preview read, the reel's small one until then.
    val small by produceState<Bitmap?>(drawnPicture(message.id, item) ?: com.chencohen.ptt.ui.contacts.keptThumb(message, item)?.asAndroidBitmap(), message.id, item.id, item.previews.firstOrNull()?.blob) {
        drawnPicture(message.id, item)?.let { value = it; return@produceState }
        // A quick reel is gone before it is worth decoding.
        if (passed) kotlinx.coroutines.delay(80)
        val bytes = preview(message.id, item.id) ?: return@produceState
        value = withContext(Dispatchers.Default) {
            com.chencohen.ptt.media.PreviewPicture.decode(bytes)
        }
    }
    // The preview clip streams through the video cache (2026-12-11, hen: as Journal plays). When that fails (its blob
    // gone from the server) it is kept here first, which asks the sharer again, and plays from the kept file once.
    var clipStreamFailed by remember(item.id) { mutableStateOf(false) }
    var clipRetried by remember(item.id) { mutableStateOf(false) }
    val clipShown = item.kind == MediaKind.VIDEO && item.clip != null && ready == null && state !is OriginalState.Streaming
    LaunchedEffect(clipStreamFailed) {
        if (clipStreamFailed && !clipRetried && fetchClip(message.id, item.id)) {
            clipRetried = true
            clipStreamFailed = false
        }
    }
    // A video sent as a plain file (its sender's phone couldn't read it as one) still plays here once it is here; one
    // the player can't play opens in another app, as any file (2026-12-01).
    val videoFile = item.kind == MediaKind.FILE && item.mime.startsWith("video/")
    var unplayable by remember(item.id, ready?.path) { mutableStateOf(false) }
    // Where the video is, kept as one player hands over to the next (preview clip, then the original).
    val at = remember(item.id) { PlayAt() }
    // On from where the chat was playing it (hen, 2026-12-22). A film's own page shares the chat's player already; its
    // original has another, so it takes over from it. Closing gives the chat this player ([VideoHandOver]); swiped
    // away, the chat's stands where this one was.
    if (active && item.kind == MediaKind.VIDEO && (item.live == null || !clipShown)) {
        val back = remember(item.id, item.live != null) { if (item.live != null) FilmPlays.takeOver(filmKey(message, item), at) else ChatClips.takeOver("${message.id}/${item.id}", at) }
        DisposableEffect(back) {
            // After the player here has said where it was.
            onDispose { android.os.Handler(android.os.Looper.getMainLooper()).post(back) }
        }
    }
    // A live film says so itself; any other video when it is played ([Player]).
    if (item.kind == MediaKind.VIDEO) HdrWindow(active && (item.clip?.hdr ?: com.chencohen.ptt.messaging.MediaHdr.SDR) != com.chencohen.ptt.messaging.MediaHdr.SDR)
    when {
        // A video beside the one shown: its poster only, no player buffering it.
        (item.kind == MediaKind.VIDEO || videoFile) && !active -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            small?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        item.kind == MediaKind.VIDEO && ready != null -> Player(ready.path, shapeOf(item), at, small, muted = muted, onPlayer = onPlayer, tap = tap) { MediaItem.fromUri(uriOf(ready.path)) }
        videoFile && ready != null && !unplayable -> Player(ready.path, shapeOf(item), muted = muted, onPlayer = onPlayer, tap = tap, failed = { unplayable = true }) { MediaItem.fromUri(uriOf(ready.path)) }
        item.kind == MediaKind.VIDEO && state is OriginalState.Streaming -> StreamedPlayer(state, shapeOf(item), at, small, stream, muted, onPlayer, tap)
        // A film of Film live: from now, or from anywhere since its start.
        clipShown && item.live != null -> FilmPage(message, item, poster = { small?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }, tap = tap)
        // The preview clip, until the original is here: read as it plays, kept in the video cache.
        clipShown && !clipStreamFailed -> {
            val blob = item.clip?.blob.orEmpty()
            Player("clipstream:$blob:$clipRetried", shapeOf(item), at, small, muted = muted, onPlayer = onPlayer, tap = tap, failed = { clipStreamFailed = true }, build = { builder ->
                builder.setMediaSourceFactory(
                    androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(ViewerVideos.source(context) { position -> streamClip(message.id, item.id, position) }),
                )
            }) { MediaItem.Builder().setUri("talk://clip/$blob").setCustomCacheKey("clip:$blob").build() }
        }
        item.kind == MediaKind.IMAGE -> {
            val full by produceState<Bitmap?>(null, ready?.path, passed) {
                val path = ready?.path?.takeIf { !passed } ?: return@produceState
                // At the screen's size, so it is quick (2026-11-28, hen: "why it takes a little time to open the image?"):
                // zooming in decodes it again, sharper.
                val side = minOf(OPEN_SIDE, context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) })
                value = withContext(Dispatchers.IO) { decodeOriginal(context, path, side) }
            }
            // Zoomed in for the first time: the original at its own pixels (as many as can be drawn), as Journal does.
            var wantSharp by remember(item.id) { mutableStateOf(false) }
            LaunchedEffect(zoom.isZoomed) { if (zoom.isZoomed) wantSharp = true }
            val sharp by produceState<Bitmap?>(null, ready?.path, wantSharp) {
                val path = ready?.path ?: return@produceState
                if (wantSharp) value = withContext(Dispatchers.IO) { decodeOriginal(context, path, zoomSide(item)) }
            }
            // The whole original is drawn: a cropped picture opens out to it.
            LaunchedEffect(full != null || sharp != null) { if (full != null || sharp != null) whole() }
            val image = sharp ?: full ?: small
            // An Ultra HDR photo glows, its preview too.
            HdrWindow(active && image?.hasGainmap() == true)
            // The minimap's picture is the whole one its outline is measured on: a cropped picture's preview is only its
            // crop, so the original's (2026-11-28, hen: "i don't think the zoom minimap rectangle is accurate").
            val whole = if (item.drawnCrop != null) full ?: sharp else small ?: full
            val minimapPicture = remember(whole) { whole?.asImageBitmap() }
            androidx.compose.runtime.SideEffect { zoom.picture = minimapPicture }
            val shownSide = image?.let { maxOf(it.width, it.height) } ?: 0
            val detail = rememberDetailLayer(item, zoom, shownSide) { ready?.path?.let { openOriginalRegions(context, it) } }
            ReportQuality(zoom, item, sharp = sharp != null, shownSide = shownSide, detail = detail)
            val ratio = when {
                item.width > 0 && item.height > 0 -> item.width.toFloat() / item.height
                image != null -> image.width.toFloat() / image.height
                else -> 1f
            }
            val pixelSide = maxOf(item.width, item.height).takeIf { it > 0 } ?: image?.let { maxOf(it.width, it.height) } ?: 0
            var screen by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
            androidx.compose.runtime.SideEffect { if (!screen.isEmpty()) zoom.layout(screen, ratio, pixelSide) }
            Box(
                Modifier.fillMaxSize()
                    .onSizeChanged { screen = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }
                    .zoomGestures { zoom }
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { tap() }, onDoubleTap = { at -> zoom.step(at - Offset(size.width / 2f, size.height / 2f)) })
                    },
            ) {
                // Until the original is here, a cropped preview sits where its part lies in the whole picture.
                val cropped = item.drawnCrop?.takeIf { image != null && image === small }
                image?.let {
                    val bitmap = remember(it) { it.asImageBitmap() }
                    if (cropped == null) Image(bitmap, null, Modifier.zoomedLayout(zoom, ratio).detailOver(detail), contentScale = ContentScale.FillBounds)
                    else Box(Modifier.zoomedLayout(zoom, ratio).drawBehind {
                        val top = size.height * cropped.top / com.chencohen.ptt.messaging.CropContent.WHOLE
                        val tall = size.height * cropped.kept / com.chencohen.ptt.messaging.CropContent.WHOLE
                        val left = size.width * cropped.left / com.chencohen.ptt.messaging.CropContent.WHOLE
                        val wide = size.width * cropped.keptWidth / com.chencohen.ptt.messaging.CropContent.WHOLE
                        drawImage(bitmap, dstOffset = androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()), dstSize = androidx.compose.ui.unit.IntSize(wide.toInt().coerceAtLeast(1), tall.toInt().coerceAtLeast(1)))
                    })
                }
            }
        }
        item.kind == MediaKind.VIDEO -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            small?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        else -> {
            // A file: opened in an app that reads it once it is here.
            LaunchedEffect(ready?.path) { ready?.let { openFile(context, it, item) } }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(item.name, color = Color.White, style = LibraryType.Body, modifier = Modifier.padding(24.dp))
            }
        }
    }
}

/** A video playing [media], fitted whole in the screen; a tap shows or hides the bars. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun Player(
    key: String,
    shape: Float,
    at: PlayAt = PlayAt(),
    poster: Bitmap? = null,
    muted: Boolean = false,
    onPlayer: (androidx.media3.common.Player?) -> Unit = {},
    tap: () -> Unit = {},
    build: (ExoPlayer.Builder) -> ExoPlayer.Builder = { it },
    failed: () -> Unit = {},
    media: () -> MediaItem,
) {
    val context = LocalContext.current
    val player = remember(key) {
        // From where the one before it is: the original takes over from the preview at the same second.
        at.handOn()
        build(ExoPlayer.Builder(context).setLoadControl(viewerLoadControl())).build().apply {
            setMediaItem(media(), at.position)
            playWhenReady = at.playing
            prepare()
        }
    }
    // The video's own shape, fitted whole in the screen: a full-screen surface stretched it to the screen's shape
    // (2026-11-28, hen: "when i play video full screen i think it cropped"; "the video still stretched"). Upright, as
    // the item says, until the player tells its own; a TextureView, so it moves and scales with the page's open move
    // (a SurfaceView ignores those).
    var ratio by remember(player) { androidx.compose.runtime.mutableFloatStateOf(shape) }
    // What the chat, or the player before it, showed stays under it until its own first picture is surely on the screen;
    // the video's own first picture only where it starts there. An opaque view is black until then, so it is one only after.
    var still by remember(player) { mutableStateOf(at.still) }
    var drawn by remember(player) { mutableStateOf(false) }
    var covered by remember(player) { mutableStateOf(true) }
    var hdr by remember(player) { mutableStateOf(false) }
    HdrWindow(hdr)
    val view = remember(player) { android.view.TextureView(context).apply { isOpaque = false; player.setVideoTextureView(this) } }
    LaunchedEffect(drawn) { if (drawn) { kotlinx.coroutines.delay(200); view.isOpaque = true; covered = false; still = null } }
    DisposableEffect(player) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() {
                drawn = true
                hdr = androidx.media3.common.ColorInfo.isTransferHdr(player.videoFormat?.colorInfo)
                at.still = null
                at.shows(player, view)
                VideoHandOver.drawnOn(player, view)
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.w("TalkMedia", "Couldn't play the video", error)
                failed()
            }

            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                if (size.width <= 0 || size.height <= 0) return
                ratio = com.chencohen.ptt.talk.VideoShape.upright(size.width * size.pixelWidthHeightRatio / size.height, size.unappliedRotationDegrees)
            }
        }
        player.addListener(listener)
        onPlayer(player)
        onDispose {
            onPlayer(null)
            // The chat's now: it plays on there.
            at.gone(player)
            VideoHandOver.drawnOn(player, null)
            at.given = VideoHandOver.away(player)
            at.position = player.currentPosition
            at.playing = player.playWhenReady
            at.ended = player.playbackState == androidx.media3.common.Player.STATE_ENDED
            player.removeListener(listener)
            if (!at.given) player.release()
        }
    }
    LaunchedEffect(player, muted) { player.volume = if (muted) 0f else 1f }
    // A tap shows or hides the bars and the controls, as on a picture (Journal's): play and pause are in the controls.
    Box(Modifier.fillMaxSize().pointerInput(player) { detectTapGestures(onTap = { tap() }) }, contentAlignment = Alignment.Center) {
        if (covered) (still ?: poster.takeIf { at.position == 0L })?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        androidx.compose.runtime.key(player) {
            AndroidView(
                factory = { view },
                modifier = if (ratio > 0f) Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1f) else Modifier.size(1.dp),
            )
        }
    }
}

/**
 * How much a viewer player reads ahead: at most [VIEWER_BUFFER_BYTES] in memory, 15 s at most (2026-12-11, hen: the app
 * ran out of memory playing a video). Media3's default holds up to 50 s and about 130 MB for a video, as the 256 MB the
 * app may use could not hold; time no longer wins over the size.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun viewerLoadControl(): androidx.media3.exoplayer.LoadControl =
    androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .setBufferDurationsMs(5_000, 15_000, 1_000, 2_000)
        .setTargetBufferBytes(VIEWER_BUFFER_BYTES)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

/** A viewer player's read-ahead in memory. */
internal const val VIEWER_BUFFER_BYTES = 16 shl 20

/** How long a video plays before the bars leave it alone. */
private const val BARS_MS = 3_000L

/** Where the small pictures of [item]'s moments come from: what is on this phone, the live film as it grows, or the preview clip as it is read. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun framesOf(context: Context, message: String, item: AttachmentContent, state: OriginalState?, film: FilmPlay?, streamClip: (String, String, Long) -> com.chencohen.ptt.media.OriginalStream?): VideoFrames? {
    val clip = item.clip
    return when {
        state is OriginalState.Ready -> FileFrames(context, uriOf(state.path))
        item.live != null -> film?.frames(context)
        clip != null -> SourceFrames(
            context, ViewerVideos.source(context) { position -> streamClip(message, item.id, position) },
            androidx.media3.datasource.DataSpec.Builder().setUri("talk://clip/${clip.blob}").setKey("clip:${clip.blob}").build(),
        )
        else -> null
    }
}

/** [item]'s shape, width over height, upright (0: not known). */
private fun shapeOf(item: AttachmentContent): Float = if (item.width > 0 && item.height > 0) item.width.toFloat() / item.height else 0f

/** An original video played from the server as it is read, never kept here (2026-11-28, hen). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun StreamedPlayer(
    state: OriginalState.Streaming,
    shape: Float,
    at: PlayAt,
    poster: Bitmap?,
    stream: (String, String, Long) -> com.chencohen.ptt.media.OriginalStream?,
    muted: Boolean,
    onPlayer: (androidx.media3.common.Player?) -> Unit,
    tap: () -> Unit,
) {
    val key = "stream:${state.messageId}/${state.itemId}"
    Player(key, shape, at, poster, muted = muted, onPlayer = onPlayer, tap = tap, build = { builder ->
        builder.setMediaSourceFactory(
            androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(StreamDataSource.Factory { position -> stream(state.messageId, state.itemId, position) }),
        )
    }) { MediaItem.fromUri("talk://$key") }
}

/** How far the original got, at the bottom: "Getting the original · 3 of 8 MB" with ✕, or why it didn't come. */
@Composable
private fun OriginalPill(
    item: AttachmentContent,
    state: OriginalState?,
    again: () -> Unit,
    cancel: () -> Unit,
    sender: String = "",
) {
    // Asked, and it waits on their phone: why, and Cancel (2026-12-06, hen).
    if (state is OriginalState.Waiting) {
        Column(
            Modifier.width(300.dp).background(Color(0xE61B1F20), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp).testTag("viewer_original_waiting"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(stringResource(R.string.media_original_asked), color = Color.White, style = LibraryType.Tiny)
            Text(waitingWords(state.waitFor, sender, item.size), color = Color(0xFFA9B4B1), style = LibraryType.Tiny)
            Text(
                stringResource(R.string.media_original_cancel_ask), color = Color(0xFF7FD1C7), style = LibraryType.Tiny,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = cancel).padding(vertical = 6.dp),
            )
        }
        return
    }
    val text = when (state) {
        null, is OriginalState.Ready, is OriginalState.Streaming -> return
        OriginalState.Asking -> stringResource(R.string.media_original_asking)
        is OriginalState.Coming -> stringResource(R.string.media_original_coming, mb(state.done), mb(state.total))
        OriginalState.Gone -> stringResource(R.string.media_original_gone)
        OriginalState.Changed -> stringResource(R.string.media_original_changed)
        OriginalState.Failed -> stringResource(R.string.media_original_failed)
        OriginalState.Unreadable -> stringResource(R.string.media_original_unreadable)
        OriginalState.Declined -> stringResource(R.string.media_original_declined, sender)
        is OriginalState.Waiting -> return
    }
    val busy = state == OriginalState.Asking || state is OriginalState.Coming
    Column(
        Modifier.width(300.dp).background(Color(0xCC1B1F20), RoundedCornerShape(24.dp)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = Color.White, style = LibraryType.Tiny, modifier = Modifier.weight(1f))
            if (busy) {
                Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = cancel), contentAlignment = Alignment.Center) {
                    Icon(LibraryIcons.Close, stringResource(R.string.media_original_stop), tint = Color.White, modifier = Modifier.size(18.dp))
                }
            } else if (state == OriginalState.Failed) {
                Text(
                    stringResource(R.string.media_original_again), color = Color(0xFFFF8A80), style = LibraryType.Tiny,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = again).padding(horizontal = 10.dp, vertical = 8.dp),
                )
            } else {
                Spacer(Modifier.height(36.dp))
            }
        }
        if (state is OriginalState.Coming && state.total > 0) {
            Box(Modifier.padding(end = 10.dp).fillMaxWidth().height(3.dp).background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))) {
                Box(Modifier.fillMaxWidth((state.done.toFloat() / state.total).coerceIn(0f, 1f)).height(3.dp).background(Color(0xFFE5484D), RoundedCornerShape(2.dp)))
            }
        }
    }
}


private fun mb(bytes: Long): String = com.chencohen.ptt.util.ByteSizes.mb(bytes)

internal fun uriOf(path: String): Uri = if (path.startsWith("content:") || path.startsWith("file:")) Uri.parse(path) else Uri.fromFile(File(path))

/** The original picture, upright, no bigger than 4096 on its long side (a 200 MP photo would not fit in memory). */
/** The original, its longer side at most [side], in graphics memory (drawn without a copy). */
internal fun decodeOriginal(context: Context, path: String, side: Int): Bitmap? = runCatching {
    val source = if (path.startsWith("content:")) ImageDecoder.createSource(context.contentResolver, Uri.parse(path)) else ImageDecoder.createSource(File(path))
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
        val long = maxOf(info.size.width, info.size.height)
        if (long > side) {
            val scale = side.toFloat() / long
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
    }
}.getOrNull()

/** The longer side an original opens at (sharp on any screen); zooming in decodes it again at [zoomSide]. */
private const val OPEN_SIDE = 4096

/** Most pixels of an original decoded for zooming (Journal's): under Android's limit for drawing a bitmap. */
private const val ZOOM_MAX_PIXELS = 24_000_000L

/** Longest side of an original decoded for zooming (larger textures fail on some GPUs). */
private const val ZOOM_MAX_SIDE = 8192

/** The longer side [item]'s original is decoded at for zooming: its own, unless that is too many pixels to draw. */
private fun zoomSide(item: AttachmentContent): Int {
    val pixels = item.width.toLong() * item.height
    val longer = maxOf(item.width, item.height)
    if (pixels <= 0) return ZOOM_MAX_SIDE
    val side = if (pixels <= ZOOM_MAX_PIXELS) longer else (longer * kotlin.math.sqrt(ZOOM_MAX_PIXELS.toDouble() / pixels)).toInt()
    return minOf(side, ZOOM_MAX_SIDE)
}

/** A file opened in an app that reads it: the one on this phone where it is, or the copy that came (FileProvider). */
private fun openFile(context: Context, ready: OriginalState.Ready, item: AttachmentContent) {
    val uri = if (ready.local) Uri.parse(ready.path) else FileProvider.getUriForFile(context, "${context.packageName}.calls", File(ready.path))
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mime.ifEmpty { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(intent, item.name)) }
}

/** Where a video is and whether it plays, handed from one player to the next. */
internal class PlayAt(
    var position: Long = 0L, var playing: Boolean = true, var ended: Boolean = false,
    /** Its player is the chat's now. */
    var given: Boolean = false,
    /** What the chat showed as the full screen took over: seen until its own first picture. */
    var still: Bitmap? = null,
) {
    private var player: androidx.media3.common.Player? = null
    private var view: android.view.TextureView? = null

    /** [player]'s pictures are on [view] now. */
    fun shows(player: androidx.media3.common.Player, view: android.view.TextureView) { this.player = player; this.view = view }

    fun gone(player: androidx.media3.common.Player) { if (this.player === player) { this.player = null; view = null } }

    /** Another player comes in place of the one showing: from where that one is, with its last picture. */
    fun handOn() {
        val before = player ?: return
        position = before.currentPosition
        playing = before.playWhenReady
        view?.takeIf { it.isAvailable }?.bitmap?.let { still = it }
    }
}

/** The quality tag (2026-12-06, hen; square since 2026-12-22, as it isn't a button): grey for the preview, teal outline while the original comes, teal once here. */
@Composable
internal fun QualityChip(quality: ViewerQuality, modifier: Modifier = Modifier) {
    val text = qualityText(quality)
    val (fill, edge, ink) = when (quality) {
        is ViewerQuality.Preview -> Triple(Color(0x66000000), Color(0x66FFFFFF), Color(0xFFDDDDDD))
        is ViewerQuality.Coming, is ViewerQuality.Asked -> Triple(Color(0x88000000), LibraryColors.Accent, Color(0xFF7FD1C7))
        is ViewerQuality.Original -> Triple(LibraryColors.Accent, LibraryColors.Accent, Color.White)
    }
    Text(
        text, color = ink, style = LibraryType.Tiny,
        modifier = modifier.clip(TagShape).background(fill)
            .border(1.dp, edge, TagShape).padding(horizontal = 8.dp, vertical = 3.dp)
            .testTag("viewer_quality"),
    )
}

@Composable
internal fun qualityText(quality: ViewerQuality): String = when (quality) {
    // Only which one it is (2026-12-07, hen: "don't mention the 4k ... i just want to know thats the original"); the
    // size and pixels are in Info.
    is ViewerQuality.Preview -> stringResource(R.string.media_quality_preview_plain)
    is ViewerQuality.Coming -> quality.percent?.let { stringResource(R.string.media_quality_coming, it) } ?: stringResource(R.string.media_quality_coming_plain)
    is ViewerQuality.Asked -> stringResource(R.string.media_quality_asked)
    is ViewerQuality.Original -> stringResource(R.string.media_quality_original_plain)
}

/**
 * "⤓ Get the original · 4K  280 MB": white, the one main action on a preview playing (2026-12-06, hen); [askFrom]: not
 * on the server, "Ask Sharon for the original".
 */
@Composable
internal fun GetOriginalButton(item: AttachmentContent, quality: String, get: () -> Unit, askFrom: String? = null) {
    Row(
        Modifier.clip(RoundedCornerShape(26.dp)).background(Color.White).clickable(onClick = get)
            .padding(start = 18.dp, end = 20.dp, top = 12.dp, bottom = 12.dp).testTag("viewer_get_original"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LibraryIcons.Download, null, tint = Color(0xFF111111), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                askFrom != null -> stringResource(R.string.media_original_ask, askFrom)
                quality.isEmpty() -> stringResource(R.string.media_original_get_plain)
                else -> stringResource(R.string.media_original_get_quality, quality)
            },
            color = Color(0xFF111111), style = LibraryType.Body, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
        if (item.size > 0) {
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.media_original_size, mb(item.size)), color = Color(0xFF555555), style = LibraryType.Tiny)
        }
    }
}

/** Why an asked original waits on [sender]'s phone ([waitFor], WaitFor bits), and its size. */
@Composable
internal fun waitingWords(waitFor: Int, sender: String, bytes: Long): String {
    val W = com.chencohen.ptt.media.WaitFor
    val size = mb(bytes)
    return when {
        W.has(waitFor, W.ANSWER) -> stringResource(R.string.media_original_waits_answer, sender, size)
        W.has(waitFor, W.EITHER) && W.has(waitFor, W.WIFI) -> stringResource(R.string.media_original_waits_either, sender, size)
        W.has(waitFor, W.EITHER) -> stringResource(R.string.media_original_waits_charging, sender, size)
        W.has(waitFor, W.WIFI) || W.has(waitFor, W.CHARGING) -> stringResource(R.string.media_original_waits_wifi, sender, size)
        else -> stringResource(R.string.media_original_waits_soon, sender, size)
    }
}

/** How long the minimap stays after the picture stops moving, with the bars hidden. */
private const val MINIMAP_LINGER_MILLIS = 1200L
