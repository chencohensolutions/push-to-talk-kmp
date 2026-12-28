package com.chencohen.ptt.ui.film

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.film.FilmRoom
import com.chencohen.ptt.media.live.LiveViewer
import com.chencohen.ptt.media.live.WatchFaces
import com.chencohen.ptt.media.live.WatchPace
import com.chencohen.ptt.media.live.pace
import com.chencohen.ptt.ui.contacts.Avatar
import kotlinx.coroutines.delay

/**
 * Who watches the live film, on the camera's screen: a small face, ringed in their colour, and on a solid tag under it how many
 * seconds behind the stage they are. It never dims (hen, 2026-12-28: "i want to see who connected with small face and the delay,
 * and don't make this half transparent"; of Fable's three hen chose B). [held]: the live is paused, so they all wait. [room]: how
 * many faces fit; the rest are counted. [open]: what a tap on it opens; null: nothing.
 */
@Composable
internal fun WatchBar(viewers: List<LiveViewer>, held: Boolean, room: Int, folk: FilmFolk, open: (() -> Unit)?) {
    val faces = remember { WatchFaces() }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val shown = remember(viewers, room, now) { faces.of(viewers, room, now) }
    val news = shown.faces.any { it.news != WatchFaces.News.NONE }
    // Who came or left is news for a few seconds only.
    LaunchedEffect(viewers, news) {
        now = SystemClock.elapsedRealtime()
        while (news) {
            delay(500)
            now = SystemClock.elapsedRealtime()
        }
    }
    if (shown.faces.isEmpty()) return
    Row(
        // Wider than who pushes leaves it while nobody does.
        Modifier.wrapContentWidth(Alignment.Start, unbounded = true).height(40.dp).testTag("film-viewers").then(if (open != null) Modifier.press(press = open) else Modifier),
        Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.padding(top = 3.dp).size(22.dp).background(FilmColors.Solid, CircleShape), Alignment.Center) { FilmIcon(FilmIcons.Eye, 15.dp, FilmColors.Second) }
        shown.faces.forEach { Watcher(it, held, folk) }
        if (shown.more > 0) Tag(Modifier.padding(top = 6.dp)) { Words("+${shown.more}", FilmType.Tiny) }
    }
}

@Composable
private fun Watcher(face: WatchFaces.Face, held: Boolean, folk: FilmFolk) {
    val who = face.viewer
    val left = face.news == WatchFaces.News.LEFT
    val said = "${who.name}, ${behind(who, held)}"
    // The tag lies over the face's lower edge.
    Box(Modifier.height(40.dp).widthIn(min = 34.dp).clearAndSetSemantics { contentDescription = said }) {
        val ring = when (face.news) {
            WatchFaces.News.CAME -> FilmColors.LiveDot
            WatchFaces.News.LEFT -> FilmColors.Muted
            WatchFaces.News.NONE -> lerp(folk.fill(who.user), Color.White, 0.25f)
        }
        Box(Modifier.align(Alignment.TopCenter).size(28.dp).background(FilmColors.Solid, CircleShape).border(2.dp, ring, CircleShape), Alignment.Center) {
            Box(if (left) Modifier.alpha(0.6f) else Modifier) { Avatar(who.user, 24.dp, who.name) }
        }
        Tag(Modifier.align(Alignment.BottomCenter)) {
            when {
                face.news != WatchFaces.News.NONE -> Words(
                    who.name, FilmType.Tiny.copy(textDecoration = if (left) TextDecoration.LineThrough else null), Modifier.widthIn(max = 64.dp),
                    color = if (left) FilmColors.Muted else FilmColors.Text,
                )
                held || who.pace == WatchPace.PAUSED -> FilmIcon(FilmIcons.Pause, 10.dp, if (held) FilmColors.Second else FilmColors.Text)
                who.pace == WatchPace.BACK -> Words(FilmRoom.clock(((who.behindMs + 500) / 1000).toInt()), FilmType.Tiny, color = FilmColors.Second)
                else -> Words(seconds(who.behindMs), FilmType.Tiny, color = if (who.pace == WatchPace.SLOW) FilmColors.Warning else FilmColors.Text)
            }
        }
    }
}

@Composable
private fun Tag(modifier: Modifier, what: @Composable () -> Unit) =
    Box(modifier.height(16.dp).widthIn(min = 30.dp).background(FilmColors.Solid, CircleShape).border(1.dp, Color(0x59FFFFFF), CircleShape).padding(horizontal = 5.dp), Alignment.Center) { what() }
