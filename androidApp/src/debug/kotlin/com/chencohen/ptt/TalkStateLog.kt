package com.chencohen.ptt

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch


/**
 * Debug builds only (docs/emulator-driving.md): one logcat line, tag TalkState, each time what the live surfaces show
 * changes, so an agent driving the emulator reads state as text instead of looking at a screenshot:
 * `adb logcat -d -s TalkState | tail -1`. The same line is worked out from the live view every screen reads
 * (liveView), one line per chat that is live or has my push. `adb shell am broadcast -n com.chencohen.ptt/.DebugTriggers
 * -a state --es chat x` logs the line again on demand.
 *
 * It starts from a ContentProvider, which Android creates before the application's first screen, so the main source
 * set has no reference to it.
 */
class TalkStateLog : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext as? TalkApp ?: return true
        app.scope.launch {
            // Providers start before Application.onCreate has set the hub up.
            kotlinx.coroutines.delay(3000)
            messagingState(app).map { line(app) }.distinctUntilChanged().collect { Log.i(TAG, it) }
        }
        return true
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    companion object {
        const val TAG = "TalkState"

        /** The state now as `chat=<user> pill=... push=... ` per live chat, or `idle`. */
        fun line(app: TalkApp): String {
            val view = liveView(app)
            // "joined": both of us hands-free (the tools wait for it).
            fun joined(c: com.chencohen.ptt.talk.live.ChatLive) = c.meHandsFree && c.talkers.any { it.handsFree }
            val parts = view.chats.values.filter { it.mine != null || it.talkers.isNotEmpty() || joined(it) || it.call != null }.map { c ->
                val pill = when {
                    joined(c) -> "joined"
                    c.mine != null && c.talkers.isNotEmpty() -> "both"
                    c.mine != null -> "mine"
                    c.talkers.isNotEmpty() -> "theirs"
                    else -> "none"
                }
                "chat=${c.chat} pill=$pill push=${c.mine?.state ?: "none"} mode=${c.mine?.mode ?: "none"} talkers=${c.talkers.size} paused=${c.paused} " +
                    "muted=${c.mutedUntil != null} call=${c.call != null} bar=${c.bar.main}/${c.bar.silence}/hang=${com.chencohen.ptt.talk.live.HangUps.liveToMe(c)}"
            }
            // A call's end kept per chat (Talk.takeHungUp): by whom, and whether I was live then (the call-ended pill).
            val ends = view.hungUps.entries.joinToString("") { (c, h) -> " ended=$c:${h.by}/${if (h.wasLive) "live" else "idle"}@${h.at}" }
            return "target=${view.target ?: "none"} " + (if (parts.isEmpty()) "idle" else parts.joinToString(" | ")) + ends
        }
    }
}
