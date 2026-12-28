package com.chencohen.ptt.ui.film

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.liveView
import com.chencohen.ptt.media.live.LivePushes
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messagingState
import com.chencohen.ptt.talk.LiveTalkVideo
import com.chencohen.ptt.talk.live.LiveTalker
import com.chencohen.ptt.ui.contacts.Avatar
import com.chencohen.ptt.ui.talk.RoomVideoView
import com.chencohen.ptt.ui.talk.TalkVideoView
import com.chencohen.ptt.ui.talk.ticking
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Who pushes in [chat] now; [speaker]: I film with the phone's own speaker beside its microphone, so their sound can be turned off, and [quiet]: it is. */
internal class FilmPushes(val talkers: List<LiveTalker>, val speaker: Boolean, val quiet: Boolean)

@Composable
internal fun rememberPushes(chat: String): FilmPushes {
    val context = LocalContext.current
    val talkers by remember(chat) { messagingState(context).map { liveView(context, it).chat(chat).talkers }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(emptyList())
    val quiet by remember(chat) { messagingState(context).map { it.talk.filmQuiet && chat !in it.talk.filmHeard }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
    val speaker by remember { messagingState(context).map { it.talk.filmQuiet }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
    return remember(talkers, speaker, quiet) { FilmPushes(talkers, speaker, quiet) }
}

/**
 * Those who push while a film is live, on its screen (hen, 2026-12-24): one large with their picture, two small, and how many
 * more. [sound]: on the camera a tap on the large one turns their sound on or off, and a tap on a small picture makes it the
 * large one; null: who watches hears them all, and their places take no taps. The sound is the chat's: all of them or none.
 */
@Composable
internal fun FilmPeople(chat: String, now: FilmPushes, folk: FilmFolk, large: FilmBox, small: List<FilmBox>, more: FilmBox?, sound: (() -> Unit)?) {
    val touch = sound != null
    // With earphones they always play: there is nothing to turn.
    fun turnSound() { if (now.speaker) sound?.invoke() }
    val pushes = remember(chat) { LivePushes() }
    var turn by remember { mutableIntStateOf(0) }
    val cast = remember(now.talkers, turn) { pushes.of(now.talkers) }
    val arriving by LiveTalkVideo.arriving.collectAsState()
    val hear = stringResource(if (now.quiet) R.string.film_tap_to_hear else R.string.film_heard)
    // Theirs stays while it fades.
    var last by remember { mutableStateOf<LiveTalker?>(null) }
    if (cast.large != null) last = cast.large
    AnimatedVisibility(cast.large != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(200)), modifier = Modifier.at(large)) {
        val who = last ?: return@AnimatedVisibility
        val name = folk.name(who.user)
        key(who.identity) {
            val ring = lerp(folk.fill(who.user), Color.White, 0.25f)
            Box(
                Modifier.fillMaxSize().testTag("film-push-large").semantics { contentDescription = if (touch) "$name, $hear" else name }
                    .then(if (touch) Modifier.press(press = ::turnSound) else Modifier),
            ) {
                if (who.video) {
                    val shape = RoundedCornerShape(16.dp)
                    Box(Modifier.fillMaxSize().clip(shape).background(Color(0xFF1E2725)).border(1.5.dp, ring, shape), Alignment.Center) {
                        Avatar(who.user, 44.dp, name)
                        val room = arriving[who.identity]
                        if (room != null) RoomVideoView(room, Modifier.fillMaxSize())
                        // The clips' one decoder can't tell a group's people apart, so there it is the face until the room has them.
                        else if (Group.idOf(chat) == null) TalkVideoView(Modifier.fillMaxSize(), cover = true, inset = false, follows = false)
                        // Over the picture, which has no round corners of its own.
                        Box(Modifier.fillMaxSize().border(1.5.dp, ring, shape))
                    }
                } else {
                    Box(Modifier.align(Alignment.Center).size(56.dp).background(FilmColors.Scrim, CircleShape).border(2.dp, ring, CircleShape), Alignment.Center) { Avatar(who.user, 52.dp, name) }
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).background(FilmColors.Deep, CircleShape).padding(horizontal = 6.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Words(ticking(who.since), FilmType.Tiny)
                }
                if (touch && now.speaker) Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).background(if (now.quiet) FilmColors.Deep else FilmColors.Solid, CircleShape)
                        .border(1.2.dp, if (now.quiet) Color.Transparent else FilmColors.Outline, CircleShape),
                    Alignment.Center,
                ) { FilmIcon(if (now.quiet) FilmIcons.Silent else FilmIcons.Speaker, 14.dp) }
            }
        }
    }
    cast.small.forEachIndexed { i, who ->
        val box = small.getOrNull(i) ?: return@forEachIndexed
        key(who.identity) {
            val name = folk.name(who.user)
            Box(
                Modifier.at(box).testTag("film-push-small").semantics { contentDescription = name }
                    .then(if (touch) Modifier.press { if (who.video) { pushes.choose(who.identity); turn++ } else turnSound() } else Modifier),
                Alignment.Center,
            ) {
                val ring = lerp(folk.fill(who.user), Color.White, 0.25f)
                Box(Modifier.size(36.dp).clip(CircleShape).background(FilmColors.Scrim).border(1.5.dp, ring, CircleShape), Alignment.Center) {
                    val room = arriving[who.identity].takeIf { who.video }
                    if (room != null) RoomVideoView(room, Modifier.size(32.dp).clip(CircleShape)) else Avatar(who.user, 32.dp, name)
                }
            }
        }
    }
    if (cast.more > 0 && more != null) Box(Modifier.at(more), Alignment.Center) {
        Box(Modifier.background(FilmColors.Solid, CircleShape).padding(horizontal = 5.dp, vertical = 1.dp)) { Words("+${cast.more}", FilmType.Tiny) }
    }
}
