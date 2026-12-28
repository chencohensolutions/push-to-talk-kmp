package com.chencohen.ptt

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.awxkee.jxlcoder.JxlCoder
import com.chencohen.ptt.messaging.Tone
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.talk.NoticeRules
import kotlinx.coroutines.launch

/**
 * Someone streams live to this user (2026-12-22, hen: "when someone streaming live to me show me a special
 * notification, not just a video icon"; docs/screens/notifications.md, "Live film"): a notification apart from the
 * chat's messages, "🔴 Dana is live" with the film's first picture, how long it has been going, and Watch, which opens it
 * live on the whole screen. It never waits for the quick-reply window. Once the film is over it goes, and the film is
 * listed as any message.
 */
object LiveNotices {
    private const val NOTE = "live"
    /** The intents' request codes, away from the chat's other notifications'. */
    private const val OFFSET = 9_000_000
    private const val TEAL = 0xFF1E5F59.toInt()

    /** [film] came in [chat], from [name] (in [group]); [listed]: it was over by the time this phone got to it. */
    fun arrive(context: Context, chat: String, name: String, group: String?, film: TextMessage, tone: Int, listed: () -> Unit) {
        val app = context.applicationContext as TalkApp
        app.scope.launch {
            liveFilmNotice(app, film.id) { now, picture ->
                when (now) {
                    LiveFilmNow.LIVE -> post(app, chat, name, group, film, tone, picture?.let(::decoded))
                    LiveFilmNow.OVER -> listed()
                    LiveFilmNow.SEEN -> Unit
                }
            }
        }
    }

    /** [chat]'s live film is over or seen: its notification goes. Whether there was one. */
    fun over(context: Context, chat: String): Boolean {
        val manager = NotificationManagerCompat.from(context)
        val id = NoticeRules.chatId(chat)
        val shown = context.getSystemService(android.app.NotificationManager::class.java).activeNotifications.any { it.tag == NOTE && it.id == id }
        if (shown) manager.cancel(NOTE, id)
        return shown
    }

    private fun decoded(bytes: ByteArray): Bitmap? = runCatching {
        val whole = (if (JxlCoder.isJXL(bytes)) JxlCoder.decode(bytes) else android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) ?: return@runCatching null
        // A notification takes a small picture only, in plain colours.
        val scale = (720f / maxOf(whole.width, whole.height)).coerceAtMost(1f)
        Bitmap.createScaledBitmap(whole, (whole.width * scale).toInt().coerceAtLeast(1), (whole.height * scale).toInt().coerceAtLeast(1), true)
            .let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    }.getOrNull()

    private fun post(context: Context, chat: String, name: String, group: String?, film: TextMessage, tone: Int, picture: Bitmap?) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val item = film.media?.items?.let { all -> all.firstOrNull { it.filmedNow } ?: all.firstOrNull { it.live != null } } ?: return
        val id = NoticeRules.chatId(chat)
        val watch = PendingIntent.getActivity(
            context, id + OFFSET,
            Intent(context, MainActivity::class.java).setAction(Notifications.ACTION_WATCH).putExtra(Notifications.EXTRA_USER, chat)
                .putExtra(Notifications.EXTRA_FILM, "${film.id}/${item.id}")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val quiet = tone == Tone.QUIET
        val channel = when (tone) {
            Tone.QUIET -> Notifications.QUIET_CHANNEL
            Tone.URGENT -> Notifications.urgentChannelId(context)
            else -> Notifications.LIVE_CHANNEL
        }
        // The message that went with it; never a private one's, which would show on the lock screen.
        val words = film.media?.caption?.takeIf { it.isNotBlank() && !film.secret } ?: context.getString(R.string.notify_live_text)
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_live)
            .setColor(TEAL)
            .setContentTitle(context.getString(R.string.notify_live, name))
            .setContentText(words)
            .apply { if (group != null) setSubText(group) }
            .apply {
                if (picture != null) {
                    setLargeIcon(picture)
                    setStyle(NotificationCompat.BigPictureStyle().bigPicture(picture).bigLargeIcon(null as Bitmap?).setSummaryText(words))
                }
            }
            // How long it has been live, counting (their clock may be ahead of this phone's).
            .setWhen((item.live?.startedAt ?: 0L).takeIf { it > 0 }?.coerceAtMost(System.currentTimeMillis()) ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setContentIntent(watch)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(quiet)
            .addAction(0, context.getString(R.string.notify_live_watch), watch)
            .addAction(Notifications.replyAction(context, chat, id + OFFSET + 2))
            .addAction(Notifications.readAction(context, chat, id + OFFSET + 4))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTE, id, notification)
            Log.i("LiveNotices", "live film in $chat: notification${if (picture == null) ", no picture" else ""}${if (quiet) ", quiet" else ""}")
        } catch (_: SecurityException) {
        }
    }
}
