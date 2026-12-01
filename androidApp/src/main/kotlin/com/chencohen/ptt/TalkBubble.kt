package com.chencohen.ptt

import android.content.Context
import com.chencohen.ptt.ui.contacts.LiveNow

/**
 * My video box may open now (PR #149's rule, "start the expanding animation only when camera is ready"; 2026-12-01,
 * hen: strictly after the camera's first frame is there, never by a timer or by the lock): its picture is there to be
 * seen as it grows. With a talk room that is the room's own track carrying my camera ([roomPicture]): the camera
 * opens as the finger slides up, so its first frame ([cameraFrame]) comes before the lock, and after the lock its
 * session is made anew to feed the room, showing nothing until the track has it (S25 log, 12:49:38: first frames
 * .019, lock .035, camera stopped .460, running again .672). Without a room, the camera's own first frame (its
 * preview shows it). A camera that never gets there never grows the box.
 */
internal fun myVideoReady(inRoom: Boolean, roomPicture: Boolean, cameraFrame: Boolean): Boolean =
    cameraFrame && (!inRoom || roomPicture)

/**
 * The floating window (docs/screens/notifications.md, "Floating window"; 2026-11-24, hen picked "A, a small pill at
 * the bottom"): with Settings › Talk › Reply bubble over other apps on and Android's "Display over other apps" allowed,
 * someone talking while the phone is in use (and the app isn't on screen) shows two small floating pieces, and the app
 * beneath stays usable (a touch outside closes nothing):
 *
 * - At the top centre, sliding down from the top edge: their video, 23.6% of the screen's height and as wide as the
 *   picture's own shape (no crop, no bars), rounded with a thin teal outline and "Name · 0:04" inside. While I send
 *   video my own picture shows there (coral outline, "You · LIVE 0:03"), side by side with theirs when both are live,
 *   with "You're both live · Make it a call" under them. Drag moves it, a swipe up puts it away, a tap opens the chat
 *   (the video goes on there without a break).
 * - Voice (2026-11-24, hen, "c, but remove the wave, make the green circle glow as the voice"): no top box; the pill
 *   grows to show the talker's face in a teal ring that glows with their voice (brightness, glow and thickness), their
 *   name and the time. My own voice push the same, with my face and my microphone.
 * - At the bottom, about 24 dp above the navigation bar: one pill, Chat · Push-to-talk · Close. Hold the push button
 *   for voice push-to-talk and let go to send (a quick tap is nothing). Sliding up while holding, to
 *   the camera-and-lock target above the button (2026-11-24, hen: "holding the button transmitting audio, sliding the
 *   button up open hands free video"), switches to hands-free video: the camera (warmed as the finger starts to slide)
 *   sends, my box shows at the top, and the button becomes a coral "■ Stop" until tapped (renewed every 55 s,
 *   as the server ends a floor at 60 s). There is no Voice | Video switch and no hands-free voice any more. A call
 *   ringing turns the pill into Answer and Decline.
 */
object TalkBubble {
    /** The floating window follows the shared state from now on ([FloatingWindows.follow]). */
    fun follow(app: TalkApp) = FloatingWindows.follow(app)

    /** The floating window may show now: the setting, Android's permission, the phone in use and unlocked. */
    fun allowed(context: Context): Boolean = FloatingWindows.allowed(context)

    /** The floating chat is open (the bar out of sight) or closed. */
    fun sheetOpen(open: Boolean) = FloatingWindows.sheetOpen(open)

    /** The floating window is on screen now. */
    val showing: Boolean get() = FloatingWindows.showing

    /** The live row's bottom edge on the screen while it shows, else 0 (the floating chat keeps below it). */
    val topRoom get() = FloatingRow.topRoom

    /** A call rings while the floating window shows: the bar becomes Answer and Decline. */
    fun incoming(context: Context, call: com.chencohen.ptt.calls.CallUi, name: String) = FloatingBar.incoming(context, call, name)

    /** The call stopped ringing. */
    fun callGone(context: Context) = FloatingBar.callGone(context)

    /** Test builds only (TestBubble): their picture's shape as if they had said it. */
    internal var pretendShape: Float?
        get() = FloatingRow.pretendShape
        set(value) { FloatingRow.pretendShape = value }

    internal fun pretendMembers(context: Context, chat: String) = FloatingRow.pretendMembers(context, chat)
    internal fun pretendLocked(on: Boolean) = FloatingBar.pretendLocked(on)
    internal fun pretendRow(context: Context, chat: String, now: LiveNow) = FloatingRow.pretendRow(context, chat, now)
    internal fun pretendShow(context: Context, chat: String, live: Boolean, video: Boolean) = FloatingWindows.pretendShow(context, chat, live, video)
}
