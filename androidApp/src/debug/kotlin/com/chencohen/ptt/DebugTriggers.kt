package com.chencohen.ptt

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.launch

/**
 * Debug builds only (adb): `am broadcast -n com.chencohen.ptt/.DebugTriggers -a quick_reply --es chat <user>` runs the
 * quick-reply window as an incoming message from <user> would; `-a wake --es chat <user>` the talk wake-up; `-a bubble
 * --es chat <user>` the floating window's pill; `-a mute --es chat <user> [--es length hour]` what the playing
 * notification's Dismiss · 5 min (or Mute 1 h) does, `-a unmute --es chat <user>` its countdown's Undo.
 * `-a transcribe --es wav <file> --es engine npu|cpu` writes out a 16 kHz mono WAV in the app's files folder with the
 * push-to-text model (logcat PushSpeech: the words and the time).
 */
class DebugTriggers : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "transcribe") return transcribe(context, intent)
        val chat = intent.getStringExtra("chat") ?: return
        Log.i("DebugTriggers", "${intent.action} $chat")
        when (intent.action) {
            "quick_reply" -> QuickReplyWindow.arrived(context, chat)
            // The same, keeping what a dismissal left: nothing shows until the chat was quiet for 5 minutes.
            "quick_reply_more" -> QuickReplyWindow.arrived(context, chat, fresh = false)
            "wake" -> TalkPlaying.debugWake(context.applicationContext as TalkApp, chat)
            // The floating window's pill, as after a push from <user> (`--ez live true`: while it goes on).
            // Growing into the chat stops at `--ef at 0.5` of the way, to be looked at (`--ef at -1`: as always again).
            "morph_hold" -> QuickReplyWindow.debugHold = intent.getFloatExtra("at", -1f).takeIf { it >= 0f }
            "mute" -> TalkDismiss.dismiss(
                context.applicationContext as TalkApp, chat, "debug",
                if (intent.getStringExtra("length") == "hour") com.chencohen.ptt.talk.MuteLength.HOUR else com.chencohen.ptt.talk.MuteLength.SHORT,
            )
            "unmute" -> TalkDismiss.undo(context.applicationContext as TalkApp, chat)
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
                speech.forced = engine?.let { it == "npu" }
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
