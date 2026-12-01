package com.chencohen.ptt.ui.talk

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.messaging.MessagingController

/**
 * The lock view's background (docs/screens/talk.md, "Woken by a push"): black over the whole app on the lock screen,
 * a push's video filling it while it plays. The floating window's own bar and pills are windows above it
 * (FloatingWindows.enterLock). It takes every touch, so nothing of the app under it is reached.
 */
@Composable
internal fun LockPushScreen(messaging: MessagingController, me: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val messagingState by messaging.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val woken = messagingState.talk.playing?.takeIf { it.video }
    // A burst heard through the talk room never "plays" (2026-11-25, hen: "my screen is off and testbot pushes video,
    // I see a blank screen"): its pictures come through the room, so the room's picture shows, else the clip's.
    val arriving by com.chencohen.ptt.talk.LiveTalkVideo.arriving.collectAsStateWithLifecycle()
    // Whoever talks to me now, by the live view (refactor step 1).
    val talkingToMe = com.chencohen.ptt.liveView(context, messagingState).chats.values.flatMap { it.talkers }.filter { it.user != me }
    val roomPicture = talkingToMe.firstNotNullOfOrNull { t -> arriving[t.identity] }
        ?: arriving.values.firstOrNull { me == null || !it.identity.startsWith("$me.") }
    // Kept while their burst goes on: a moment without pictures (the room moving to a sharper layer) takes their
    // picture out of "arriving", and the screen went black for a second (2026-11-25, hen: "the screen blinks"); the
    // same view stays and the pictures go on in it.
    val heldPicture = remember { arrayOfNulls<com.chencohen.ptt.talk.LiveTalkVideo.Live>(1) }
    if (roomPicture != null) heldPicture[0] = roomPicture
    else if (talkingToMe.isEmpty()) heldPicture[0] = null
    val shownPicture = roomPicture?.let { r -> heldPicture[0]?.takeIf { it.track === r.track } ?: r } ?: heldPicture[0]
    Box(
        Modifier.fillMaxSize().background(Color.Black).testTag("lock-push").pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        },
    ) {
        when {
            shownPicture != null -> RoomVideoView(shownPicture, Modifier.fillMaxSize().testTag("lock-push-video"))
            woken != null -> TalkVideoView(Modifier.fillMaxSize().testTag("lock-push-video"), cover = true)
        }
    }
}
