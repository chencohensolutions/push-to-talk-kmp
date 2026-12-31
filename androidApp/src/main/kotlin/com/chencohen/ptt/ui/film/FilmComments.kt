package com.chencohen.ptt.ui.film

import android.content.Context
import android.os.SystemClock
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.media.live.CommentShade
import com.chencohen.ptt.media.live.CommentView
import com.chencohen.ptt.media.live.LiveComment
import com.chencohen.ptt.media.live.LiveComments
import com.chencohen.ptt.messaging.ChatNames
import com.chencohen.ptt.messaging.MessageBar
import com.chencohen.ptt.messaging.PreviewKind
import com.chencohen.ptt.messagingState
import com.chencohen.ptt.myUser
import com.chencohen.ptt.sendComment
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.live.PillRings
import com.chencohen.ptt.ui.style.chatHue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * The comments over a live film, on the camera's screen and on the full screen of who watches (docs/screens/film.md,
 * "Comments on the picture"; hen, 2026-12-24): small see-through bubbles in the chat's colours that scroll, go away and
 * come back by [CommentView]'s rules, and what is written to them.
 */
@Stable
internal class FilmTalk(context: Context, val chat: String, val film: String, val item: String) {
    private val app = context.applicationContext
    private val kept = app.getSharedPreferences("film_comments", Context.MODE_PRIVATE)

    var view by mutableStateOf(CommentView(hidden = kept.getBoolean(HIDDEN, false)))
        private set
    private var now by mutableLongStateOf(SystemClock.elapsedRealtime())

    /** The comments on the screen, oldest first: a new one a moment after the one before it. */
    var shown by mutableStateOf<List<LiveComment>>(emptyList())
        private set

    /** The newest, while it rises to its place. */
    var risen: String? = null
        private set

    /** Grows as someone writes while they are hidden: the button's edge blinks. */
    var blink by mutableIntStateOf(0)
        private set

    /** What is being written, whether its box is open, and whose comment it answers. */
    var words by mutableStateOf(TextFieldValue())
        private set
    var writing by mutableStateOf(false)
        private set
    var answers by mutableStateOf<LiveComment?>(null)
        private set

    val seen: Boolean get() = view.seen(now)

    fun change(by: CommentView.(Long) -> CommentView) {
        now = SystemClock.elapsedRealtime()
        val next = view.by(now)
        if (next.hidden != view.hidden) kept.edit().putBoolean(HIDDEN, next.hidden).apply()
        view = next
    }

    fun write(to: LiveComment?) {
        answers = to?.takeIf(::answered)
        writing = true
        change { writing(true, it) }
    }

    /** While writing: to [comment] instead; on the same one, or one that can't be answered, to everyone. */
    fun answer(comment: LiveComment) {
        answers = comment.takeIf { answered(it) && it.id != answers?.id }
    }

    /** Mine aren't answered, and the film's own words are to everyone, as a comment is. */
    private fun answered(comment: LiveComment) = !comment.mine && comment.id != film

    fun stopWriting() {
        if (!writing) return
        writing = false
        change { writing(false, it) }
    }

    /**
     * The box's words changed. A keyboard gives back the word it was still composing just after Send or as it goes: a box
     * already closed takes nothing, or what was sent would wait in it again (hen, 2026-12-24).
     */
    fun typed(value: TextFieldValue) {
        if (writing && value.text.length <= 4_000) words = value
    }

    fun send() {
        val body = words.text.trim()
        if (body.isNotEmpty()) sendComment(app, chat, body, film, item, answers?.id.orEmpty())
        words = TextFieldValue()
        answers = null
        stopWriting()
    }

    /** The film ended or was left: words not sent wait in the chat's own box. */
    fun leave() {
        OnFilm.leave(chat, words.text)
        words = TextFieldValue()
        writing = false
    }

    suspend fun follow() {
        var first = true
        messagingState(app).map { it.conversations[chat].orEmpty() }.distinctUntilChanged { a, b -> a === b }
            .map { LiveComments.of(it, film) }.distinctUntilChanged().flowOn(Dispatchers.Default)
            .collect { all ->
                val known = shown.mapTo(HashSet()) { it.id }
                val fresh = all.filter { it.id !in known }
                if (first) {
                    first = false
                    // What was written before I came is there to read, but nobody "wrote now".
                    if (all.isNotEmpty() && !view.hidden) change { came("", it) }
                } else {
                    fresh.forEachIndexed { i, c ->
                        risen = c.id
                        // A crowd at once comes at once.
                        if (fresh.size in 2..CROWD && i < fresh.lastIndex) shown = all.filter { it.id !in fresh.drop(i + 1).map { f -> f.id } }
                        else if (i == fresh.lastIndex) shown = all
                        change { came(c.user, it) }
                        if (view.hidden && !c.mine) blink++
                        if (fresh.size in 2..CROWD && i < fresh.lastIndex) delay(300)
                    }
                }
                shown = all
            }
    }

    suspend fun passTime() {
        while (true) {
            delay(250)
            change { tick(it) }
        }
    }

    private companion object {
        const val HIDDEN = "hidden"
        const val CROWD = 6
    }
}

@Composable
internal fun rememberFilmTalk(chat: String, film: String, item: String): FilmTalk {
    val context = LocalContext.current
    val talk = remember(chat, film, item) { FilmTalk(context, chat, film, item) }
    LaunchedEffect(talk) { talk.follow() }
    LaunchedEffect(talk) { talk.passTime() }
    androidx.compose.runtime.DisposableEffect(talk) { onDispose { talk.leave() } }
    return talk
}

/** The colours and names of a chat's people, for what is drawn over its film. */
@Stable
internal class FilmFolk(private val fills: (String) -> Color, private val names: (String) -> String) {
    /** [user]'s bubble ("" mine), in its deep shade: its words are white. */
    fun fill(user: String) = fills(user)
    fun name(user: String) = names(user)

    /** The same see-through, over a picture as bright as [light]. */
    fun fill(user: String, light: Float): Color = CommentShade.over(light).let { lerp(fill(user), Color.Black, it.deeper).copy(alpha = it.alpha) }
}

@Composable
internal fun rememberFilmFolk(chat: String): FilmFolk {
    val context = LocalContext.current
    val you = stringResource(R.string.group_you)
    val state by remember(chat) { messagingState(context).distinctUntilChanged { a, b -> a.talkSettings === b.talkSettings && a.groups === b.groups && a.contacts === b.contacts } }
        .collectAsStateWithLifecycle(remember(chat) { messagingState(context).value })
    return remember(state, chat, you) {
        val members = PillRings.membersOf(state, chat)
        val me = myUser(context)
        val settings = state.talkSettings
        val made = HashMap<String, Color>()
        FilmFolk(
            { user ->
                made.getOrPut(user) {
                    val mine = user.isEmpty()
                    val hue = PillRings.hueOf(settings, chat, mine, user, members, me)
                    val chosen = chatHue(hue, lightPage = false, settings.brightOf(chat)) ?: if (mine) Color(PillRings.MINE_DEFAULT) else THEIRS
                    // However light the chat's own is, white words have to read on it.
                    generateSequence(chosen) { lerp(it, Color.Black, 0.1f) }.first { it.luminance() < 0.183f }
                }
            },
            { user -> if (user.isEmpty()) you else ChatNames.user(state, user) },
        )
    }
}

/** Their bubbles where no colour was chosen: the dark page's raised grey. */
private val THEIRS = Color(0xFF1E2725)

/** A comment's words. */
internal val WORDS = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White, shadow = Shadow(Color(0x99000000), Offset(0f, 1f), 3f))

/**
 * The list, in the box [modifier] gives it. [light]: how bright the picture under it is. [lines] of each at most; [picked]: the one
 * being answered. [tap] a comment, or ([beside]) the picture between them, at a place from the list's corner.
 */
@Composable
internal fun FilmCommentList(talk: FilmTalk, folk: FilmFolk, light: Float, modifier: Modifier, lines: Int = 2, picked: String? = null, tap: (LiveComment) -> Unit, beside: (Offset) -> Unit) {
    val seen = talk.seen && talk.shown.isNotEmpty()
    val alpha by animateFloatAsState(if (seen) 1f else 0f, tween(if (seen) 200 else if (talk.view.cameAt + CommentView.QUIET_MS <= SystemClock.elapsedRealtime()) 400 else 120), label = "comments")
    if (!seen && alpha == 0f) return
    val direction = if (LocalConfiguration.current.layoutDirection == View.LAYOUT_DIRECTION_RTL) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        val list = rememberLazyListState()
        val rows = remember(talk.shown) { talk.shown.asReversed() }
        val newest = rows.firstOrNull()?.id
        val was = remember { arrayOf(newest) }
        val follows = !talk.view.back && !talk.view.finger
        SideEffect {
            if (was[0] != newest && follows) list.requestScrollToItem(0)
            was[0] = newest
        }
        // Only a finger scrolls them back; they return by themselves, or by the sign.
        val dragged = remember { booleanArrayOf(false) }
        LaunchedEffect(list) {
            snapshotFlow { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }.collect { at -> if (at || dragged[0]) talk.change { scrolled(!at, it) } }
        }
        LaunchedEffect(talk.view.back, talk.view.finger) { if (!talk.view.back && !talk.view.finger && list.firstVisibleItemIndex + list.firstVisibleItemScrollOffset > 0) list.animateScrollToItem(0) }
        val density = LocalDensity.current
        val pull = remember(talk) {
            object : NestedScrollConnection {
                var past = 0f
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    if (consumed.y != 0f) dragged[0] = true
                    // Nothing older is left: pulled down further, they go.
                    past = if (available.y > 0) past + available.y else 0f
                    if (past > with(density) { 36.dp.toPx() }) { past = 0f; talk.change { away() } }
                    return Offset.Zero
                }
            }
        }
        val tapped by rememberUpdatedState(beside)
        val faded = if (talk.view.back) 24.dp else 12.dp
        Box(modifier.graphicsLayer { this.alpha = alpha }.testTag("film-comments")) {
            LazyColumn(
                Modifier.fillMaxSize()
                    .pointerInput(talk) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            pull.past = 0f
                            dragged[0] = false
                            talk.change { finger(true, it) }
                            try {
                                do { val e = awaitPointerEvent(PointerEventPass.Final) } while (e.changes.any { it.pressed })
                            } finally {
                                talk.change { finger(false, it) }
                            }
                        }
                    }
                    .pointerInput(Unit) { detectTapGestures { tapped(it) } }
                    .nestedScroll(pull)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val top = 28.dp.toPx() / size.height
                        val bottom = if (talk.view.back) 24.dp.toPx() / size.height else 0f
                        drawRect(Brush.verticalGradient(0f to Color.Transparent, top to Color.Black, 1f - bottom to Color.Black, 1f to if (talk.view.back) Color.Transparent else Color.Black), blendMode = BlendMode.DstIn)
                    },
                state = list, reverseLayout = true, contentPadding = PaddingValues(top = 28.dp, bottom = faded.coerceAtMost(12.dp)), overscrollEffect = null,
            ) {
                items(rows, key = { it.id }) { c ->
                    val rise = remember { Animatable(if (c.id == talk.risen && c.id == newest) 1f else 0f) }
                    LaunchedEffect(Unit) { rise.animateTo(0f, tween(200)) }
                    CommentRow(
                        c, folk, light, lines, c.id == picked,
                        Modifier.animateItem(fadeInSpec = tween(200), placementSpec = tween(200), fadeOutSpec = null).graphicsLayer { translationY = rise.value * 12.dp.toPx() },
                    ) { tap(c) }
                }
            }
            if (talk.view.back) Newest(talk, Modifier.align(Alignment.BottomStart))
        }
    }
}

/** Scrolled back: how many came since, and by whom; a tap goes to them. */
@Composable
private fun Newest(talk: FilmTalk, modifier: Modifier) {
    val label = stringResource(R.string.film_comments_newest, talk.view.missed)
    Box(modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).testTag("film-comments-newest").semantics { contentDescription = label }.press { talk.change { scrolled(false, it) } }, Alignment.Center) {
        Row(Modifier.heightIn(min = 28.dp).background(FilmColors.Panel, CircleShape).border(1.dp, FilmColors.Outline, CircleShape).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            talk.view.from?.let { Avatar(it, 20.dp) }
            FilmIcon(FilmIcons.Down, 18.dp)
            if (talk.view.missed > 0) Words("${talk.view.missed.coerceAtMost(99)}", FilmType.SmallStrong, Modifier.padding(end = 4.dp))
        }
    }
}

@Composable
private fun CommentRow(c: LiveComment, folk: FilmFolk, light: Float, lines: Int, picked: Boolean, modifier: Modifier, tap: () -> Unit) {
    val fill = folk.fill(c.user, light)
    val round = 12.dp
    val near = 4.dp
    val shape = if (c.mine) RoundedCornerShape(round, if (c.first) round else near, if (c.last) round else near, round)
    else RoundedCornerShape(if (c.first) round else near, round, round, if (c.last) round else near)
    val said = wordsOf(c)
    val whole = "${folk.name(c.user)}: $said"
    Row(modifier.fillMaxWidth().padding(top = if (c.first) 4.dp else 2.dp), if (c.mine) Arrangement.End else Arrangement.Start, Alignment.Top) {
        if (!c.mine) {
            Box(Modifier.size(20.dp).offset(y = 3.dp)) { if (c.first) Avatar(c.user, 20.dp, folk.name(c.user)) }
            Spacer(Modifier.width(6.dp))
        }
        Row(
            Modifier.widthIn(max = 232.dp).clip(shape).background(fill).then(if (picked) Modifier.border(1.5.dp, Color.White, shape) else Modifier)
                .testTag("film-comment").semantics(mergeDescendants = true) { contentDescription = whole }.press(press = tap).padding(10.dp, 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            c.answers?.let { to ->
                FilmIcon(FilmIcons.Answer, 13.dp)
                Avatar(to, 14.dp, folk.name(to))
                Spacer(Modifier.width(5.dp))
            }
            if (c.spoken) {
                FilmIcon(FilmIcons.Mic, 14.dp)
                Spacer(Modifier.width(4.dp))
            }
            Words(said, WORDS, lines = lines)
        }
    }
}

/** What a comment that isn't words is, as a notification says it. */
@Composable
private fun wordsOf(c: LiveComment): String = when (c.kind) {
    PreviewKind.VOICE, PreviewKind.BURST -> stringResource(R.string.chats_voice)
    PreviewKind.PICTURE -> stringResource(R.string.media_picture)
    PreviewKind.VIDEO -> stringResource(R.string.media_video)
    PreviewKind.FILE -> stringResource(R.string.media_file)
    PreviewKind.LOCATION -> stringResource(R.string.location_preview)
    PreviewKind.PRIVATE -> stringResource(R.string.chat_private_message)
    PreviewKind.DELETED -> stringResource(R.string.chat_deleted)
    PreviewKind.CALL, PreviewKind.TEXT, PreviewKind.CAPTION -> c.text.replace('\n', ' ')
}

/** Hides the comments, and shows them; while they are hidden it says who wrote, and how many. */
@Composable
internal fun FilmCommentsButton(talk: FilmTalk, folk: FilmFolk, modifier: Modifier) {
    val view = talk.view
    val from = view.from.takeIf { view.hidden && view.missed > 0 }
    val label = if (!view.hidden && talk.seen) stringResource(R.string.film_comments_hide) else if (from != null) stringResource(R.string.film_comments_show_new, view.missed) else stringResource(R.string.film_comments_show)
    val lit = remember { Animatable(0f) }
    LaunchedEffect(talk.blink) {
        if (talk.blink == 0) return@LaunchedEffect
        lit.animateTo(1f, tween(150))
        lit.animateTo(0f, tween(450))
    }
    Box(modifier.testTag("film-comments-hide").semantics { contentDescription = label }.press { talk.change { button(it) } }, Alignment.Center) {
        val edge = if (from != null) lerp(FilmColors.Outline, lerp(folk.fill(from), Color.White, 0.35f), lit.value) else FilmColors.Outline
        Box(Modifier.size(40.dp).background(FilmColors.Scrim, CircleShape).border((1.2f + 1.3f * lit.value).dp, edge, CircleShape), Alignment.Center) {
            if (from == null) FilmIcon(if (view.hidden) FilmIcons.NoComments else FilmIcons.Comments, 20.dp) else Avatar(from, 22.dp, folk.name(from))
        }
        if (from != null) Box(Modifier.align(Alignment.TopEnd).heightIn(min = 16.dp).widthIn(min = 16.dp).background(FilmColors.Hand, CircleShape).padding(horizontal = 4.dp), Alignment.Center) {
            Words("${view.missed.coerceAtMost(99)}", FilmType.Side, color = FilmColors.Ink)
        }
    }
}

/** Opens the box for a comment to everyone; its dot says that words wait in it. */
@Composable
internal fun FilmWriteButton(talk: FilmTalk, modifier: Modifier) {
    val label = stringResource(R.string.film_comment_write)
    Box(modifier.testTag("film-comment-write").semantics { contentDescription = label }.press { talk.write(talk.answers) }, Alignment.Center) {
        Box(Modifier.size(40.dp).background(FilmColors.Scrim, CircleShape).border(1.2.dp, FilmColors.Outline, CircleShape), Alignment.Center) { FilmIcon(FilmIcons.Pen, 20.dp) }
        if (talk.words.text.isNotBlank()) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(9.dp).background(FilmColors.Go, CircleShape))
    }
}

/** What [content] is lies as the app's language does, though the camera's screen is left to right in every one. */
@Composable
internal fun OwnSides(content: @Composable () -> Unit) {
    val direction = if (LocalConfiguration.current.layoutDirection == View.LAYOUT_DIRECTION_RTL) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction, content = content)
}

/** Where a comment is written, over the keyboard: Enter sends it and the arrow at its end begins a new line, or the other way (Settings › Talk › Enter sends the message). It grows up. */
@Composable
internal fun FilmWriteBox(talk: FilmTalk, folk: FilmFolk, modifier: Modifier) = Box(modifier, Alignment.BottomCenter) {
    val to = talk.answers
    val hint = if (to != null) stringResource(R.string.film_comment_answer, folk.name(to.user)) else stringResource(R.string.film_comment_hint)
    OwnSides {
        WriteBox(talk.words, talk::typed, hint, "film-comment", talk::send, enterSends = com.chencohen.ptt.ui.contacts.rememberEnterSends()) {
            if (to != null) {
                FilmIcon(FilmIcons.Answer, 15.dp, FilmColors.Second)
                Avatar(to.user, 20.dp, folk.name(to.user))
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

/** The box over the keyboard, with the focus from the start: a comment's, and the message's that goes with a film. [tag]: its tags' beginning; [enterSends]: off, Enter breaks the line and the button is Send; [lead]: before the words. */
@Composable
internal fun WriteBox(words: TextFieldValue, typed: (TextFieldValue) -> Unit, hint: String, tag: String, send: () -> Unit, enterSends: Boolean = true, lead: @Composable () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    fun newLine() {
        if (words.text.isBlank()) return
        val next = MessageBar.newLine(words.text, words.selection.start, words.selection.end)
        typed(TextFieldValue(next.text, TextRange(next.caret)))
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).background(FilmColors.Card, RoundedCornerShape(22.dp)).border(1.5.dp, FilmColors.Go, RoundedCornerShape(22.dp)).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        lead()
        BasicTextField(
            words, typed,
            Modifier.weight(1f).padding(vertical = 10.dp).focusRequester(focus)
                // A keyboard with keys, as in the chat: Enter sends, Shift+Enter breaks the line, or the other way.
                .onPreviewKeyEvent { e ->
                    val enter = e.key == Key.Enter || e.key == Key.NumPadEnter
                    val sends = e.isShiftPressed != enterSends
                    if (enter && e.type == KeyEventType.KeyDown) { if (sends) { if (words.text.isNotBlank()) send() } else if (enterSends) newLine() }
                    enter && (enterSends || sends)
                }
                .testTag("$tag-box").semantics { contentDescription = hint },
            textStyle = WORDS.copy(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 21.sp, shadow = null), cursorBrush = SolidColor(FilmColors.Go), maxLines = 3,
            // The keyboard never takes the whole screen sideways: the film has to be seen.
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (enterSends) ImeAction.Send else ImeAction.Default, platformImeOptions = PlatformImeOptions("nm")),
            keyboardActions = KeyboardActions(onSend = { send() }),
            decorationBox = { field -> Box { if (words.text.isEmpty()) Words(hint, FilmType.Row.copy(fontWeight = FontWeight.Normal), color = FilmColors.Muted); field() } },
        )
        if (!enterSends) {
            val sendIt = stringResource(R.string.chat_send)
            Box(Modifier.size(44.dp).testTag("$tag-send").semantics { contentDescription = sendIt }.press { if (words.text.isNotBlank()) send() }, Alignment.Center) {
                Box(Modifier.size(32.dp).background(if (words.text.isBlank()) FilmColors.Go.copy(alpha = 0.4f) else FilmColors.Go, CircleShape), Alignment.Center) { FilmIcon(FilmIcons.Send, 18.dp) }
            }
        } else {
            val line = stringResource(R.string.chat_new_line)
            Box(
                Modifier.size(44.dp).testTag("$tag-line").semantics { contentDescription = line }.press { newLine() },
                Alignment.Center,
            ) { FilmIcon(FilmIcons.NewLine, 19.dp, FilmColors.Second) }
        }
    }
}
