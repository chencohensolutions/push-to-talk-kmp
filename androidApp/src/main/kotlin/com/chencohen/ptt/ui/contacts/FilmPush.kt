package com.chencohen.ptt.ui.contacts

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.liveView
import com.chencohen.ptt.messaging.MessagingController
import com.chencohen.ptt.talk.LiveTalkVideo
import com.chencohen.ptt.talk.live.ChatLive
import com.chencohen.ptt.talk.live.LockKind
import com.chencohen.ptt.talk.live.MuteGesture
import com.chencohen.ptt.talkVideoCapture
import com.chencohen.ptt.ui.media.FilmPlays
import com.chencohen.ptt.ui.talk.PushVideoPreview
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The chat's Push over a live film on the whole screen (docs/screens/film.md; hen, 2026-12-22: "maybe add push button when
 * viewing live?", "i want to be able to see their expressions"): the same button with its camera and lock halves, going
 * to [chat], where the film is. The chat's own screen stays under the film and keeps my push's run as always. While I
 * push, the film is soft here, and my own picture is over Push. [shown]: the full screen's controls are; what I
 * send keeps Push there without them.
 */
@Composable
internal fun FilmPush(chat: String, messaging: MessagingController, shown: Boolean, press: () -> Unit, micDenied: () -> Unit) {
    val here by rememberChatLive(chat, messaging)
    val mine = here.mine
    LaunchedEffect(mine != null) { FilmPlays.soft = mine != null }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { FilmPlays.soft = false } }
    AnimatedVisibility(shown || mine != null, enter = fadeIn(), exit = fadeOut()) {
        Column(Modifier.fillMaxWidth().testTag("film-push"), horizontalAlignment = Alignment.CenterHorizontally) {
            // Only out of the talk room: without one the camera has a single preview, which the chat under this has.
            val room by LiveTalkVideo.local.collectAsStateWithLifecycle()
            if (mine?.video == true && mine.live && room != null) Box(
                Modifier.padding(bottom = 4.dp).size(84.dp, 112.dp).clip(RoundedCornerShape(16.dp)).border(1.5.dp, Color.White, RoundedCornerShape(16.dp)).testTag("film-push-me"),
            ) { PushVideoPreview(Modifier.fillMaxSize(), cover = true) }
            // Only Push, as narrow as it is, in the screen's middle.
            Box(Modifier.padding(vertical = 4.dp)) { PushAlone(chat, here, messaging, press, micDenied) }
        }
    }
}

/** [chat]'s live side as it is now, for a screen over the chat's own. */
@Composable
internal fun rememberChatLive(chat: String, messaging: MessagingController): State<ChatLive> {
    val context = LocalContext.current
    return remember(messaging, chat) { messaging.state.map { liveView(context, it).chat(chat) }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(remember(messaging, chat) { liveView(context, messaging.currentState).chat(chat) })
}

/** The chat's own Push with its camera and lock halves and nothing beside it, as narrow as it is: over a live film, and on the folded chat under its map. */
@Composable
internal fun PushAlone(chat: String, here: ChatLive, messaging: MessagingController, press: () -> Unit, micDenied: () -> Unit) {
    val context = LocalContext.current
    val call by remember(messaging) { messaging.state.map { liveView(context, it).call != null }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
    val mine = here.mine
    val busy = stringResource(R.string.talk_camera_busy)
    fun cameraBusy() {
        // Another app has the camera: voice only, and said so, as in the chat.
        if (talkVideoCapture?.cameraBusy?.value == true) Toast.makeText(context, busy, Toast.LENGTH_SHORT).show()
    }
    val actions = remember(press, micDenied) { ConversationActions(startVoice = press, finishVoice = { messaging.releaseTalk(it) }, micDenied = micDenied) }
    ChatButtons(
        compact = false, talking = mine != null, recording = false, actions = actions, handsFree = here.meHandsFree,
        oneLine = true, half = true,
        urgent = mine?.urgent == true, cantHear = here.cantHear.isNotEmpty(), ring = here.pushRing,
        sliding = { messaging.warmCamera(if (it) chat else null) },
        lock = {
            cameraBusy()
            messaging.lockTalk(LockKind.VIDEO)
        },
        muteTarget = MuteGesture.offerFor(here.meHandsFree, mine?.state, mine?.video == true, call),
        switchCamera = { on ->
            if (on) cameraBusy()
            messaging.lockTalk(if (on) LockKind.VIDEO else LockKind.VOICE)
        },
        stopLive = { messaging.stopTalk(chat) },
        press = press,
        release = { lock ->
            when (lock) {
                PushLock.VOICE -> messaging.lockTalk(LockKind.VOICE)
                PushLock.URGENT -> messaging.lockTalk(LockKind.URGENT)
                PushLock.NONE -> messaging.releaseTalk(true)
            }
        },
    )
}
