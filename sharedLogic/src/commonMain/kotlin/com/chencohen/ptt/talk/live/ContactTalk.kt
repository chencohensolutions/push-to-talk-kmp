package com.chencohen.ptt.talk.live

/**
 * Voice call and Video call on a contact's page (2026-12-01, hen: "they don't start the old ringing call"): the chat
 * opens and my push there goes hands-free, voice, or video with Full screen open on it. Nothing rings and nothing new
 * is decided here: they are Full screen's own microphone and camera buttons ([FullScreen.media]), so the same live
 * room and rules carry them as sliding Push up, and the microphone and camera are live only while the screen shows
 * live. Both apps' contact pages use it (MessagingController.talkFromContact).
 */
object ContactTalk {
    /** What one of the two buttons does in [chat], with my [run] there now. */
    data class Start(
        /** Full screen opens on the chat (Video call). */
        val fullScreen: Boolean,
        /** The events for my push there, in order. */
        val events: List<PushEvent>,
    )

    fun start(chat: String, run: MyRun?, video: Boolean): Start =
        Start(fullScreen = video, events = FullScreen.media(chat, run, microphone = true, camera = video))
}
