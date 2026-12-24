package com.chencohen.ptt.ui.media

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.film.FilmTalkPlaces
import com.chencohen.ptt.film.watchPlaces
import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.ui.film.FilmColors
import com.chencohen.ptt.ui.film.FilmCommentList
import com.chencohen.ptt.ui.film.FilmCommentsButton
import com.chencohen.ptt.ui.film.FilmFolk
import com.chencohen.ptt.ui.film.FilmPeople
import com.chencohen.ptt.ui.film.FilmTalk
import com.chencohen.ptt.ui.film.FilmType
import com.chencohen.ptt.ui.film.FilmWriteBox
import com.chencohen.ptt.ui.film.FilmWriteButton
import com.chencohen.ptt.ui.film.Words
import com.chencohen.ptt.ui.film.at
import com.chencohen.ptt.ui.film.brightness
import com.chencohen.ptt.ui.film.press
import com.chencohen.ptt.ui.film.rememberPushes

/** Where the comments, the box and who pushes are over a film watched on the whole screen, whose shape is [shape] (width for 1 high). [bar]: the controls' height while they show. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberWatchPlaces(width: Float, height: Float, shape: Float, bar: Float): FilmTalkPlaces {
    val density = LocalDensity.current
    val cut = WindowInsets.displayCutout
    val tall = height > width
    val top = (if (tall) maxOf(cut.getTop(density), WindowInsets.statusBarsIgnoringVisibility.getTop(density)) else 0) / density.density
    val bottom = (if (tall) WindowInsets.navigationBarsIgnoringVisibility.getBottom(density) else 0) / density.density
    val right = cut.getRight(density, LayoutDirection.Ltr) / density.density
    return remember(width, height, shape, bar, top, bottom, right) {
        val wide = minOf(width, height * shape)
        val film = FilmBox((width - wide) / 2, (height - wide / shape) / 2, wide, wide / shape)
        watchPlaces(width - if (tall) 0f else right, height, top, bottom, film, bar)
    }
}

/**
 * Over a live film on the whole screen (docs/screens/film.md, "Comments on the picture"; hen, 2026-12-24): its comments, the
 * box to write one, and those who push, in [places]. Everyone who pushes is heard, and the film is soft meanwhile. [tap]: a
 * tap between the comments, which is the film's.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FilmWatch(message: TextMessage, item: AttachmentContent, talk: FilmTalk, folk: FilmFolk, places: FilmTalkPlaces, height: Float, tap: () -> Unit) {
    val density = LocalDensity.current
    val pushes = rememberPushes(message.user)
    val talked = pushes.talkers.isNotEmpty()
    SideEffect { FilmPlays.talked = talked }
    DisposableEffect(Unit) { onDispose { FilmPlays.talked = false } }
    val keyboard = WindowInsets.imeAnimationTarget.getBottom(density) / density.density
    var up by remember(talk.writing) { mutableStateOf(false) }
    LaunchedEffect(talk.writing, keyboard > 0) { if (talk.writing) { if (keyboard > 0) up = true else if (up) talk.stopWriting() } }
    BackHandler(talk.writing) { talk.stopWriting() }
    Box(Modifier.fillMaxSize()) {
        // The box stands on the keyboard, and the comments over it when they don't fit where they were.
        val box = FilmBox(if (places.row) 12f else places.list.x, height - keyboard - 54, if (places.row) places.push.right - 12 else maxOf(places.list.width, places.push.x - 16 - places.list.x), 48f)
        val list = if (!talk.writing || places.list.bottom <= box.y - 4) places.list else {
            val low = box.y - 4
            places.list.copy(y = maxOf(4f, low - places.list.height), height = low - maxOf(4f, low - places.list.height))
        }
        val look: suspend (FilmBox) -> Float? = { part -> if (places.row) 0f else FilmPlays.of(filmKey(message, item))?.glance(with(density) { part.x.dp.toPx() }, with(density) { part.y.dp.toPx() }, with(density) { part.width.dp.toPx() }, with(density) { part.height.dp.toPx() }) }
        FilmCommentList(
            talk, folk, brightness(talk, list, look), Modifier.at(list), lines = if (talk.writing) 1 else 2, picked = talk.answers?.id.takeIf { talk.writing },
            tap = { c -> if (talk.writing) talk.answers = if (c.mine || c.id == talk.answers?.id) null else c else talk.write(c) },
        ) { _: Offset -> if (talk.writing) talk.stopWriting() else tap() }
        FilmPeople(message.user, pushes, folk, places.push, places.small, places.more, touch = false)
        if (talk.writing) {
            FilmWriteBox(talk, folk, Modifier.at(FilmBox(box.x, box.bottom - 100, box.width, 100f)))
        } else {
            FilmCommentsButton(talk, folk, Modifier.at(places.hide))
            if (!places.row) FilmWriteButton(talk, Modifier.at(places.write))
            else Box(
                Modifier.at(places.write).background(FilmColors.Card, RoundedCornerShape(22.dp)).border(1.2.dp, FilmColors.Go.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
                    .testTag("film-comment-write").press { talk.write(talk.answers) }.padding(horizontal = 12.dp),
                Alignment.CenterStart,
            ) {
                val kept = talk.words.text
                Words(kept.ifBlank { stringResource(R.string.film_comment_hint) }, FilmType.Caption, color = if (kept.isBlank()) FilmColors.Muted else FilmColors.Text)
            }
        }
    }
}

/** How bright this film's picture is in a part of the window, in pixels; null when it isn't drawn. */
internal fun android.view.TextureView.brightness(x: Float, y: Float, width: Float, height: Float): Float? {
    if (!isAvailable || this.width == 0 || this.height == 0) return null
    val at = IntArray(2).also(::getLocationInWindow)
    val small = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
    getBitmap(small)
    fun part(from: Float, long: Int) = (from / long * 16).toInt()
    val left = part(x - at[0], this.width).coerceIn(0, 15)
    val top = part(y - at[1], this.height).coerceIn(0, 15)
    val right = part(x + width - at[0], this.width).coerceIn(left + 1, 16)
    val bottom = part(y + height - at[1], this.height).coerceIn(top + 1, 16)
    return Bitmap.createBitmap(small, left, top, right - left, bottom - top).brightness()
}
