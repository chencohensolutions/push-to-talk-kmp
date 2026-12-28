package com.chencohen.ptt.ui.film

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.film.FilmBox
import com.chencohen.ptt.film.FilmMessage
import com.chencohen.ptt.film.FilmMessagePlaces

/**
 * The message that goes with a live film, while its box is open on the camera (docs/screens/film.md, "A message with the film"; hen,
 * 2026-12-26). The words themselves are the camera's ([FilmState.caption]): [keep] gives it each change.
 */
@Stable
internal class FilmCaption(private val keep: (String) -> Unit) {
    /** What is in the open box, with its caret; null: it is closed. */
    var open by mutableStateOf<TextFieldValue?>(null)
        private set

    val writing: Boolean get() = open != null

    fun write(words: String) {
        open = TextFieldValue(words, TextRange(words.length))
    }

    /** As in [FilmTalk.typed], a closed box takes nothing. */
    fun typed(value: TextFieldValue) {
        val now = open ?: return
        if (!FilmMessage.takes(now.text, value.text)) return
        open = value
        keep(value.text)
    }

    /** Send, Back, the keyboard put away or a tap on the small picture: nothing is sent, the words stay. */
    fun close() {
        val words = open?.text ?: return
        open = null
        if (words.isBlank()) keep("")
    }
}

/** Before filming: the chat's resting box, or what was [written] as my bubble with its ✕. [to]: the chat's name; [light]: how bright the picture under it is. */
@Composable
internal fun FilmCaptionBox(caption: FilmCaption, written: String, to: String, folk: FilmFolk, places: FilmMessagePlaces, light: Float, clear: () -> Unit) = OwnSides {
    if (written.isBlank()) {
        val hint = stringResource(R.string.film_caption_hint, to)
        val dash = lerp(folk.fill(""), Color.White, 0.5f)
        Row(
            Modifier.at(places.box).background(FilmColors.Deep, RoundedCornerShape(16.dp))
                .drawBehind {
                    drawRoundRect(dash, cornerRadius = CornerRadius(16.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
                }
                .testTag("film-caption-box").semantics { contentDescription = hint }.press { caption.write("") }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilmIcon(FilmIcons.Pen, 17.dp, FilmColors.Second)
            Spacer(Modifier.width(10.dp))
            Words(hint, FilmType.Body, color = FilmColors.Second)
        }
    } else {
        val told = stringResource(R.string.film_caption_told)
        val remove = stringResource(R.string.film_caption_clear)
        Row(Modifier.at(places.written), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f, fill = false).fillMaxHeight().testTag("film-caption").semantics(mergeDescendants = true) { contentDescription = "$written. $told" }.press { caption.write(written) },
                Alignment.CenterStart,
            ) {
                Box(Modifier.background(folk.fill("", light), RoundedCornerShape(12.dp)).padding(10.dp, 4.dp)) { Words(written, WORDS, lines = 2) }
            }
            Box(Modifier.size(44.dp).testTag("film-caption-clear").semantics { contentDescription = remove }.press(press = clear), Alignment.Center) {
                Box(Modifier.size(28.dp).background(FilmColors.Scrim, CircleShape).border(1.2.dp, FilmColors.Outline, CircleShape), Alignment.Center) { FilmIcon(FilmIcons.Close, 15.dp) }
            }
        }
        places.told?.let { at -> Row(Modifier.at(at), verticalAlignment = Alignment.CenterVertically) { Told(told, icon = FilmIcons.Clock) } }
    }
}

/** The open box, at the bottom of [at], and over it whom it goes to: it rises as the box grows. */
@Composable
internal fun FilmCaptionWrite(caption: FilmCaption, to: String, at: FilmBox, goes: Int = R.string.film_caption_goes) {
    val words = caption.open ?: return
    OwnSides {
        Column(Modifier.at(at), Arrangement.Bottom) {
            Words(stringResource(goes, to), FilmType.Caption, Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(8.dp))
            WriteBox(words, caption::typed, stringResource(R.string.film_caption_hint, to), "film-caption-write", caption::close) {}
        }
    }
}
