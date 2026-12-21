package com.chencohen.ptt

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.launch

/**
 * Debug builds only (adb): `am broadcast -n com.chencohen.ptt/.DebugTriggers -a quick_reply --es chat <user>` runs the
 * quick-reply window as an incoming message from <user> would; `-a wake --es chat <user>` the talk wake-up (`--es push voice|video` with the
 * push pretended on the lock view); `-a bubble
 * --es chat <user>` the floating window's pill; `-a mute --es chat <user> [--es length hour]` what the playing
 * notification's Dismiss · 5 min (or Mute 1 h) does, `-a unmute --es chat <user>` its countdown's Undo.
 * `-a end_call --es chat <user>` ends the call there (Talk.endCall).
 * `-a transcribe --es wav <file> --es engine npu|cpu` writes out a 16 kHz mono WAV in the app's files folder with the
 * push-to-text model (logcat PushSpeech: the words and the time). `-a row --es chat <user> --es theirs voice|video|none
 * --es mine voice|video|none [--ef shape 0.75]` pretends both sides live in
 * the floating window's row (no camera, no sound, nothing sent), each hands-free or not: the video pill's cases.
 */
class DebugTriggers : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "transcribe") return transcribe(context, intent)
        // `-a frames --el ms 8000`: every frame the app shows, for comparing a move with the UI lab's (DebugFrames).
        if (intent.action == "frames") {
            val ms = intent.getLongExtra("ms", 4000L)
            android.os.Handler(android.os.Looper.getMainLooper()).post { DebugFrames.front()?.let { DebugFrames.grab(it, ms) } ?: Log.i("DebugFrames", "no activity in front") }
            return
        }
        // `-a call_trace --ez on true|false`: every move the call's motion is asked for, in the log (CallTrace), the
        // app's and the UI lab's alike, to compare their sequences (CallMotion.trace).
        if (intent.action == "call_trace") {
            DebugFrames.trace(intent.getBooleanExtra("on", true))
            return
        }
        if (intent.action == "state") {
            Log.i(TalkStateLog.TAG, TalkStateLog.line(context.applicationContext as TalkApp))
            return
        }
        val chat = intent.getStringExtra("chat") ?: return
        Log.i("DebugTriggers", "${intent.action} $chat")
        when (intent.action) {
            "quick_reply" -> QuickReplyWindow.arrived(context, chat)
            // The same, keeping what a dismissal left: nothing shows until the chat was quiet for 5 minutes.
            "quick_reply_more" -> QuickReplyWindow.arrived(context, chat, fresh = false)
            // A made-up message in <user>'s floating chat, shown there only (nothing sent or kept): `--es text hi`,
            // `--ez mine true`, `--el agoSeconds 880`; "bubble_clear" takes them all away.
            "bubble_add" -> {
                val now = System.currentTimeMillis()
                QuickReplyWindow.debugMessages.value += com.chencohen.ptt.messaging.TextMessage(
                    id = "debug-${System.nanoTime()}", user = chat, outgoing = intent.getBooleanExtra("mine", false),
                    body = intent.getStringExtra("text") ?: "hello", at = now - intent.getLongExtra("agoSeconds", 0L) * 1_000,
                )
                QuickReplyWindow.arrived(context, chat)
            }
            "bubble_clear" -> QuickReplyWindow.debugMessages.value = emptyList()
            // <user>'s chat shown as read whole by them while they are in it (nothing sent): "pretend_read_off" ends it.
            "pretend_read" -> com.chencohen.ptt.ui.contacts.ChatDebug.pretendRead.value = chat
            "pretend_read_off" -> com.chencohen.ptt.ui.contacts.ChatDebug.pretendRead.value = null
            // The chats' user ids with their names, to the log (the id `quick_reply` and `bubble_add` take).
            "contacts" -> Log.i("DebugTriggers", messagingState(context.applicationContext).value.contacts.joinToString { "${it.user}=${it.name} paired=${it.paired}" })
            // With `--es push voice|video` it also pretends the push on the lock view (nothing sent or heard).
            "wake" -> {
                val app = context.applicationContext
                val push = intent.getStringExtra("push")
                if (push != null) TalkPlaying.debugHold = true
                TalkPlaying.debugWake(app as TalkApp, chat)
                if (push != null) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    { TalkBubble.pretendShow(app, chat, live = true, video = push == "video") }, 2_500,
                )
            }
            // The Hang up as with these chats live to me, `--es chats testbot,hen` (none: as it really is): nothing is
            // sent or heard, and hanging up one of them only takes it off.
            "hang_fake" -> pretendHangUps.value = intent.getStringExtra("chats").orEmpty().split(',')
                .filter { it.isNotBlank() }.map { com.chencohen.ptt.talk.live.HangUp(it, it) }
            // The floating window's pill, as after a push from <user> (`--ez live true`: while it goes on).
            // Growing into the chat stops at `--ef at 0.5` of the way, to be looked at (`--ef at -1`: as always again).
            "morph_hold" -> QuickReplyWindow.debugHold = intent.getFloatExtra("at", -1f).takeIf { it >= 0f }
            "mute" -> TalkDismiss.dismiss(
                context.applicationContext as TalkApp, chat, "debug",
                if (intent.getStringExtra("length") == "hour") com.chencohen.ptt.talk.MuteLength.HOUR else com.chencohen.ptt.talk.MuteLength.SHORT,
            )
            // End call in <user>'s chat, as its button does, also while I'm hands-free (no button shows then): the other
            // side's joined call-ended pill.
            "end_call" -> endCall(context.applicationContext, chat)
            "unmute" -> TalkDismiss.undo(context.applicationContext as TalkApp, chat)
            "row" -> {
                fun kind(extra: String) = when (intent.getStringExtra(extra)) {
                    "voice" -> com.chencohen.ptt.ui.contacts.LiveKind.Voice
                    "video" -> com.chencohen.ptt.ui.contacts.LiveKind.Video
                    else -> com.chencohen.ptt.ui.contacts.LiveKind.None
                }
                if (intent.hasExtra("shape")) TalkBubble.pretendShape = intent.getFloatExtra("shape", 0.75f)
                val now = System.currentTimeMillis()
                TalkBubble.pretendRow(
                    context.applicationContext, chat,
                    com.chencohen.ptt.ui.contacts.LiveNow(
                        theirs = kind("theirs"), mine = kind("mine"), theirUser = chat, theirName = chat, theirSince = now - 20_000, mySince = now - 6_000, bothLive = true,
                    ),
                )
            }
            "bubble" -> TalkBubble.pretendShow(context.applicationContext, chat, live = intent.getBooleanExtra("live", false), video = false)
        }
    }

    private fun transcribe(context: Context, intent: Intent) {
        val wav = java.io.File(context.filesDir, intent.getStringExtra("wav") ?: return)
        val engine = intent.getStringExtra("engine")
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            try {
                val speech = com.chencohen.ptt.speech.PushSpeech(context.applicationContext)
                // engine: qnn, litert_npu, cpu ("npu": qnn).
                speech.forced = engine?.let { name -> com.chencohen.ptt.speech.PushSpeech.Engine.entries.first { it.key == if (name == "npu") "qnn" else name } }
                val bytes = wav.readBytes()
                val pcm = java.nio.ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val samples = FloatArray(pcm.remaining()) { pcm.get(it) / 32768f }
                repeat(2) { round ->
                    val started = System.currentTimeMillis()
                    val spoken = speech.transcribeSamples(samples)
                    Log.i("PushSpeech", "debug ${wav.name} $engine round $round: ${System.currentTimeMillis() - started} ms: ${spoken?.text}")
                }
                speech.unloadNow()
            } catch (e: Throwable) {
                Log.w("PushSpeech", "debug ${wav.name} $engine failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
