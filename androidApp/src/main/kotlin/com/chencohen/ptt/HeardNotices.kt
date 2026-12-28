package com.chencohen.ptt

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import com.chencohen.ptt.messaging.ChatNames
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.talk.HeardPushes
import com.chencohen.ptt.talk.NoticeRules
import com.chencohen.ptt.talk.TalkUiState

/**
 * A push heard outside its chat stays in the shade as a text would (2026-12-22, hen: "i want to be able to see
 * notification like it was text, if i replied from the pill the notification dismissed"; docs/screens/notifications.md,
 * "Heard push"): one silent notification per chat, its pushes not answered yet as lines (their words, or "Talk · 0:06"),
 * with Play, Reply and Mark as read. What is listed is the shared [HeardPushes]; this follows the talk state for it
 * ([step], from TalkPlaying) and draws. A push of mine there, the chat opened or read, or a swipe takes it away.
 * A push not heard is TalkNotifications' missed push, as before.
 */
object HeardNotices {
    private const val TAG = "HeardNotices"
    /** Beside the chat's texts and its missed push, under the same id. */
    private const val NOTE = "heard"
    /** The intents' request codes, away from the chat's other notifications'. */
    private const val OFFSET = 6_000_000

    private val pushes = HeardPushes()

    /** The talk state, or what is on screen, changed. */
    internal fun step(app: TalkApp, talk: TalkUiState, view: com.chencohen.ptt.talk.live.LiveView) {
        val state = messagingState(app).value
        val playing = (talk.playing ?: view.heard)?.takeIf { it.from != myUser(app) }
        val heard = playing?.let { p ->
            val handsFree = view.chat(p.chat).talkers.any { it.clip == p.clip && it.handsFree }
            HeardPushes.Now(p.chat, p.clip, p.from, p.video, handsFree)
        }
        val mine = view.chats.values.filter { it.mine != null }.map { it.chat }.toSet()
        // Who pushes to my live film was on the camera's screen, as in the floating chat: nothing of them is left to say.
        val seen = com.chencohen.ptt.ui.film.OnFilm.chat ?: state.front.floatingChat
        val changed = synchronized(pushes) {
            pushes.step(heard, mine, state.front.chatInFront, seen, System.currentTimeMillis())
        }
        changed.forEach { draw(app, it) }
    }

    /** The words of push [clip] came. */
    fun words(context: Context, clip: String, text: String) {
        synchronized(pushes) { pushes.words(clip, text) }?.let { draw(context, it) }
    }

    /** [chat] was read or answered, or its notification swiped away. */
    fun clear(context: Context, chat: String) {
        synchronized(pushes) { pushes.clear(chat) }
        NotificationManagerCompat.from(context).cancel(NOTE, NoticeRules.chatId(chat))
    }

    private fun draw(context: Context, chat: String) {
        val id = NoticeRules.chatId(chat)
        val lines = synchronized(pushes) { pushes.of(chat) }
        if (lines.isEmpty()) {
            NotificationManagerCompat.from(context).cancel(NOTE, id)
            return
        }
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val state = messagingState(context).value
        val group = Group.idOf(chat)?.let { g -> state.groups.firstOrNull { it.id == g } }
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName(context.getString(R.string.notify_you)).build())
        if (Group.idOf(chat) != null) {
            style.setConversationTitle(group?.name?.ifBlank { null } ?: context.getString(R.string.group_unnamed)).setGroupConversation(true)
        }
        for (p in lines) {
            val length = com.chencohen.ptt.util.Elapsed.clock((p.ms / 1000).coerceAtLeast(1L))
            val line = p.text ?: if (p.video) context.getString(R.string.media_video) + " · " + length else context.getString(R.string.chats_burst_length, length)
            style.addMessage(line, p.at, Person.Builder().setName(ChatNames.user(state, p.from)).setKey(p.from).build())
        }
        val last = lines.last()
        fun open(action: String, request: Int) = PendingIntent.getActivity(
            context, id + OFFSET + request,
            Intent(context, MainActivity::class.java).setAction(action).putExtra(Notifications.EXTRA_USER, chat).putExtra(TalkNotifications.EXTRA_CLIP, last.clip)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // The chat's message channel, silent: its voice was the sound.
        val channel = if (state.talkSettings.softMessage) Notifications.SOFT_CHANNEL else Notifications.CHANNEL
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setContentIntent(open(Notifications.ACTION_OPEN, 0))
            .setDeleteIntent(
                PendingIntent.getBroadcast(
                    context, id + OFFSET + 1,
                    Intent(context, NotificationActions::class.java).setAction(Notifications.ACTION_HEARD_AWAY).putExtra(Notifications.EXTRA_USER, chat),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .addAction(Notifications.replyAction(context, chat, id + OFFSET + 2))
            .addAction(0, context.getString(R.string.talk_notify_play), open(TalkNotifications.ACTION_PLAY, 3))
            .addAction(Notifications.readAction(context, chat, id + OFFSET + 4))
            .setSilent(true)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTE, id, notification)
            Log.i(TAG, "heard push in $chat: ${lines.size} in a silent notification")
        } catch (_: SecurityException) {
        }
    }
}
