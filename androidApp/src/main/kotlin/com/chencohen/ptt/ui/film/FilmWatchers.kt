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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmRoom
import com.chencohen.ptt.media.live.LiveViewer
import com.chencohen.ptt.media.live.WatchFaces
import com.chencohen.ptt.media.live.WatchPace
import com.chencohen.ptt.media.live.pace
import com.chencohen.ptt.ui.contacts.Avatar
import kotlinx.coroutines.delay

/**
 * Who watches the live film, on the camera's screen: a small face and how far behind the stage each is, in one solid bar that never
 * dims (hen, 2026-12-28: "i want to see who connected with small face and the delay, and don't make this half transparent").
 * [held]: the live is paused, so they all wait. [room]: how many faces fit; the rest are counted. [open]: what a tap on it opens;
 * null: nothing, and it has no button's edge.
 */
@Composable
internal fun WatchBar(viewers: List<LiveViewer>, held: Boolean, room: Int, open: (() -> Unit)?) {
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
        Modifier.wrapContentWidth(Alignment.Start, unbounded = true).height(28.dp).clip(CircleShape).background(FilmColors.Solid)
            .then(if (open != null) Modifier.border(1.2.dp, FilmColors.Outline, CircleShape) else Modifier)
            .testTag("film-viewers").then(if (open != null) Modifier.press(press = open) else Modifier).padding(start = 9.dp, end = 10.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        FilmIcon(FilmIcons.Eye, 16.dp, FilmColors.Second)
        shown.faces.forEach { Watcher(it, held) }
        if (shown.more > 0) Words("+${shown.more}", FilmType.SmallStrong, color = FilmColors.Second)
    }
}

@Composable
private fun Watcher(face: WatchFaces.Face, held: Boolean) = OwnSides {
    val who = face.viewer
    val left = face.news == WatchFaces.News.LEFT
    val said = "${who.name}, ${behind(who, held)}"
    Row(Modifier.clearAndSetSemantics { contentDescription = said }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        val ring = when (face.news) {
            WatchFaces.News.CAME -> Modifier.border(1.7.dp, FilmColors.LiveDot, CircleShape).padding(2.dp)
            WatchFaces.News.LEFT -> Modifier.alpha(0.6f)
            WatchFaces.News.NONE -> Modifier
        }
        Box(ring) { Avatar(who.user, if (face.news == WatchFaces.News.CAME) 18.dp else 20.dp, who.name) }
        when {
            face.news != WatchFaces.News.NONE -> Words(
                who.name, FilmType.CaptionStrong.copy(textDecoration = if (left) TextDecoration.LineThrough else null), Modifier.widthIn(max = 72.dp),
                color = if (left) FilmColors.Muted else FilmColors.Text,
            )
            held || who.pace == WatchPace.PAUSED -> FilmIcon(FilmIcons.Pause, 13.dp, if (held) FilmColors.Second else FilmColors.Text)
            who.pace == WatchPace.BACK -> Words(FilmRoom.clock(((who.behindMs + 500) / 1000).toInt()), FilmType.CaptionStrong, color = FilmColors.Second)
            else -> Words(stringResource(R.string.film_viewer_short, seconds(who.behindMs)), FilmType.CaptionStrong, color = if (who.pace == WatchPace.SLOW) FilmColors.Warning else FilmColors.Text)
        }
    }
}
