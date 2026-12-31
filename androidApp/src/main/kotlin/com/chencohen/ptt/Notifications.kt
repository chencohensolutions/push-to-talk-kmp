package com.chencohen.ptt

import com.chencohen.ptt.messaging.QuickReply

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.chencohen.ptt.messaging.Contact
import com.chencohen.ptt.messaging.Group
import com.chencohen.ptt.messaging.MessageNotifier
import com.chencohen.ptt.messaging.TextMessage
import com.chencohen.ptt.messaging.Tone
import kotlinx.coroutines.launch

/**
 * Notifications for texts (docs/screens/notifications.md): one per conversation, Android's messaging style, with
 * Reply (typed in the notification) and Mark as read. A text read here or on another phone of the user takes it down.
 * Nothing of a text goes through Google: FCM only woke the phone, and the text was read from the server's queue.
 */
class Notifications(private val context: Context) : MessageNotifier {
    override fun incoming(contact: Contact, unread: List<TextMessage>) {
        @Suppress("NAME_SHADOWING") val unread = besideFilm(contact.user, unread) ?: return
        if (live(contact.user, contact.name, null, contact.user, unread) { contactListed(contact, unread) }) return
        contactListed(contact, com.chencohen.ptt.talk.NoticeRules.listed(unread))
    }

    /** [unread] of [chat] without the comments the camera shows on its own screen (OnFilm); null when the newest is one of them: nothing to say. */
    private fun besideFilm(chat: String, unread: List<TextMessage>): List<TextMessage>? =
        if (unread.lastOrNull()?.let { com.chencohen.ptt.ui.film.OnFilm.shows(chat, it) } == true) null else unread.filter { !com.chencohen.ptt.ui.film.OnFilm.shows(chat, it) }

    private fun contactListed(contact: Contact, unread: List<TextMessage>) =
        showOrHold(contact.user, styleOf(contact, unread), unread.size, toneOf(unread, contact.user, contact.user), loud = ringsLoud(unread, contact.user, contact.user), voice = unread.lastOrNull()?.voice != null, beep = chatBeeps(context, contact.user))

    private fun styleOf(contact: Contact, unread: List<TextMessage>): NotificationCompat.MessagingStyle {
        val sender = Person.Builder().setName(contact.name).setKey(contact.user).build()
        val me = Person.Builder().setName(context.getString(R.string.notify_you)).build()
        val style = NotificationCompat.MessagingStyle(me)
        unread.takeLast(MAX_LINES).forEach { style.addMessage(lineOf(it), it.at, sender) }
        return style
    }

    /** The newest of [unread] is a film being filmed now: it has a notification of its own (LiveNotices), else [listed]. */
    private fun live(chat: String, name: String, group: String?, from: String, unread: List<TextMessage>, listed: () -> Unit): Boolean {
        val film = com.chencohen.ptt.talk.NoticeRules.liveFilm(unread) ?: return false
        LiveNotices.arrive(context, chat, name, group, film, toneOf(unread, chat, from), listed)
        return true
    }

    override fun filmOver(contact: Contact?, group: Group?, unread: List<TextMessage>) {
        val chat = group?.chat ?: contact?.user ?: return
        // Only in place of its live one: swiped away, it doesn't come back.
        if (!LiveNotices.over(context, chat)) return
        val listed = com.chencohen.ptt.talk.NoticeRules.listed(unread)
        val style = if (group != null) styleOf(group, listed) else styleOf(contact!!, listed)
        show(chat, style, listed.size, silent = true, tone = toneOf(listed, chat, listed.lastOrNull()?.author ?: chat))
    }

    override fun photosJoined(contact: Contact?, group: Group?, unread: List<TextMessage>) {
        val chat = group?.chat ?: contact?.user ?: return
        // Only the one that is there: swiped away, or never shown (the floating chat has it), it doesn't come.
        val id = idOf(chat)
        if (context.getSystemService(NotificationManager::class.java).activeNotifications.none { it.tag == TAG && it.id == id }) return
        val listed = com.chencohen.ptt.talk.NoticeRules.listed(unread)
        val style = if (group != null) styleOf(group, listed) else styleOf(contact!!, listed)
        show(chat, style, listed.size, silent = true, tone = toneOf(listed, chat, listed.lastOrNull()?.author ?: chat))
    }

    /**
     * The quick-reply window takes the message when it shows it (2026-11-23, hen): then no notification, only its sound
     * (MessageAlert); one is posted, silently, if the window closes without a reply or the chat opened. Otherwise (the
     * window off, not allowed, the chat open in front, the screen off) the notification as always. A push's words that
     * came as a text ([voice]) never open the window (2026-12-12, hen: "when i push to sharon voice, it opens the chat
     * floating window, it shouldn't"): heard, they are read and never come here; not heard, the shade (or the window
     * already open on that chat takes them, as it would any message).
     */
    private fun showOrHold(chat: String, style: NotificationCompat.MessagingStyle, count: Int, tone: Int = Tone.NORMAL, loud: Boolean = false, voice: Boolean = false, beep: Boolean = true) {
        if (count == 0) return
        // Sent quietly (2026-12-01, hen): no sound, no vibration, no heads-up, no quick-reply window: only the shade.
        if (tone == Tone.QUIET) {
            android.util.Log.i(TAG, "message for $chat: quiet notification")
            show(chat, style, count, silent = true, tone = tone)
            return
        }
        // Urgent (a contact let through Do Not Disturb): straight to the shade on its own channel, no window.
        if (tone == Tone.URGENT) {
            // Ringing loudly (2026-12-05, hen; UrgentRinger): the notification silent, with Stop, and the alarm rings.
            if (loud) {
                android.util.Log.i(TAG, "message for $chat: urgent notification, ringing loudly")
                show(chat, style, count, silent = true, tone = tone, ringing = true)
                UrgentRinger.ring(context, chat, messagingState(context).value.talkSettings.urgentLoudLevel)
                return
            }
            android.util.Log.i(TAG, "message for $chat: urgent notification")
            show(chat, style, count, tone = tone)
            return
        }
        // Held while a woken push plays, held by the quick reply window, or the shade: shared (QuickReplyHold).
        when (hold.arrive(chat, style to count, TalkPlaying.quiet) {
            if (voice && !QuickReplyWindow.showing(chat)) QuickReply.Step.None else QuickReplyWindow.arrive(context, chat)
        }) {
            com.chencohen.ptt.messaging.MessagePlace.HELD_WHILE_WOKEN -> android.util.Log.i(TAG, "message for $chat: held while a woken burst plays")
            com.chencohen.ptt.messaging.MessagePlace.WINDOW_OPENED -> {
                android.util.Log.i(TAG, "message for $chat: in the quick-reply window, no notification")
                if (beep) QuickReplyWindow.alertWhenShown(context)
            }
            com.chencohen.ptt.messaging.MessagePlace.WINDOW_HAS_IT -> android.util.Log.i(TAG, "message for $chat: in the quick-reply window, no notification")
            com.chencohen.ptt.messaging.MessagePlace.SHADE -> {
                android.util.Log.i(TAG, "message for $chat: ${if (beep) "notification" else "silent notification, the chat was busy"}")
                show(chat, style, count, silent = !beep, tone = tone)
            }
        }
    }

    /**
     * How the newest unread is notified (the shared ChatSilences.noticeTone): quiet when sent quietly or while the
     * chat's messages or voice are silenced (the options card's tiles, Silence beside Push, Dismiss), urgent only for a contact the user lets through
     * Do Not Disturb ([chat] or [from] being the contact; an urgent one is never quieted), else ordinary.
     */
    private fun toneOf(unread: List<TextMessage>, chat: String, from: String): Int {
        val tone = unread.lastOrNull()?.tone ?: return Tone.NORMAL
        return noticeTone(context, chat, from, tone)
    }

    /** The newest unread was sent urgent and its writer may ring loudly here (UrgentRing.ringsLoud). */
    private fun ringsLoud(unread: List<TextMessage>, chat: String, from: String): Boolean {
        val tone = unread.lastOrNull()?.tone ?: return false
        return com.chencohen.ptt.messaging.UrgentRing.ringsLoud(messagingState(context).value.talkSettings, chat, from, tone)
    }

    /** The window closed with [chat] unanswered: its notification now, silent. */
    fun unanswered(chat: String) {
        val (style, count) = hold.unanswered(chat) ?: return
        android.util.Log.i(TAG, "message for $chat: left unanswered in the window, silent notification")
        show(chat, style, count, silent = true)
    }

    /**
     * The window would have opened on [chat], but a full-screen app (a game, a video) has the screen (2026-12-12, hen):
     * its notification now, as it would have been without the window, sound and all.
     */
    fun fullScreen(chat: String) {
        val (style, count) = hold.unanswered(chat) ?: return
        android.util.Log.i(TAG, "message for $chat: a full-screen app has the screen, notification")
        show(chat, style, count, silent = !chatBeeps(context, chat))
    }

    /** [chat] was answered or opened from the window: nothing to post. */
    fun answered(chat: String) = hold.answered(chat)

    private val hold = com.chencohen.ptt.messaging.QuickReplyHold<Pair<NotificationCompat.MessagingStyle, Int>>()

    /** A woken burst is over: the messages that came meanwhile, in the shade, silently. */
    fun postQuietly() {
        for ((chat, sc) in hold.wokenOver()) {
            android.util.Log.i(TAG, "message for $chat: posted silently after the woken burst")
            show(chat, sc.first, sc.second, silent = true)
        }
    }

    /** A group's: the group's name on top, each line with who wrote it (their contact's name, ChatNames.user). */
    override fun incomingGroup(group: Group, unread: List<TextMessage>) {
        @Suppress("NAME_SHADOWING") val unread = besideFilm(group.chat, unread) ?: return
        val author = unread.lastOrNull()?.author.orEmpty()
        val name = com.chencohen.ptt.messaging.ChatNames.user(messagingState(context).value, author)
        if (live(group.chat, name, group.name.ifBlank { context.getString(R.string.group_unnamed) }, author, unread) { groupListed(group, unread) }) return
        groupListed(group, com.chencohen.ptt.talk.NoticeRules.listed(unread))
    }

    private fun groupListed(group: Group, unread: List<TextMessage>) {
        val author = unread.lastOrNull()?.author.orEmpty()
        // One beep for a busy chat (2026-12-15, hen; one-to-one too, 2026-12-16): silent while its last message came within five minutes (ChatBeeps).
        showOrHold(group.chat, styleOf(group, unread), unread.size, toneOf(unread, group.chat, author), loud = ringsLoud(unread, group.chat, author), voice = unread.lastOrNull()?.voice != null, beep = chatBeeps(context, group.chat))
    }

    private fun styleOf(group: Group, unread: List<TextMessage>): NotificationCompat.MessagingStyle {
        val me = Person.Builder().setName(context.getString(R.string.notify_you)).build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle(group.name.ifBlank { context.getString(R.string.group_unnamed) })
            .setGroupConversation(true)
        val state = messagingState(context).value
        unread.takeLast(MAX_LINES).forEach { m ->
            val author = m.author.orEmpty()
            style.addMessage(lineOf(m), m.at, Person.Builder().setName(com.chencohen.ptt.messaging.ChatNames.user(state, author)).setKey(author).build())
        }
        return style
    }

    /** [user]: the conversation's key (a contact, or a group's chat). */
    private fun show(user: String, style: NotificationCompat.MessagingStyle, count: Int, silent: Boolean = false, tone: Int = Tone.NORMAL, ringing: Boolean = false) {
        if (count == 0) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val id = idOf(user)
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_USER, user)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val reply = replyAction(context, user, id)
        val read = readAction(context, user, id)
        val soft = messagingState(context).value.talkSettings.softMessage
        val channel = when {
            tone == Tone.QUIET -> QUIET_CHANNEL
            tone == Tone.URGENT -> urgentChannelId(context)
            soft -> SOFT_CHANNEL
            else -> CHANNEL
        }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (tone == Tone.QUIET) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            // "🌙 silent" in the top line (2026-12-01, hen; the moon since 2026-12-02).
            .apply { if (tone == Tone.QUIET) setSubText(context.getString(R.string.notify_silent_label)) }
            .addAction(reply)
            .addAction(read)
            .setNumber(count)
            .setSilent(silent)
            .apply {
                if (ringing) {
                    // Stop first; swiping it away stops the ringing too. Its top line says why it rings.
                    clearActions()
                    addAction(stopAction(context, user, id))
                    addAction(reply)
                    addAction(read)
                    setSubText(context.getString(R.string.notify_ringing_label))
                    setDeleteIntent(stopIntent(context, user, id))
                    setCategory(NotificationCompat.CATEGORY_ALARM)
                }
            }
            .build()
        NotificationManagerCompat.from(context).notify(TAG, id, notification)
    }

    /** A text's line, "Private message" for a private one (never its words: they show on the lock screen), or "Voice message" / "Talk" for a clip. */
    private fun lineOf(message: TextMessage): String = when (message.clip?.kind) {
        // A film that was live and is over (its words, when it has some).
        null -> if (message.secret) context.getString(R.string.chat_private_message) else if (message.media?.caption.isNullOrBlank() && message.media?.items?.any { it.live != null } == true) context.getString(R.string.live_was) else if (message.location != null) previewLine(message) else message.body
        com.chencohen.ptt.messaging.ClipKind.VOICE -> context.getString(R.string.chats_voice)
        com.chencohen.ptt.messaging.ClipKind.BURST -> context.getString(R.string.chats_burst)
    }

    /** A message in one line as the chat list says it (the shared MessagePreview): its words, or what kind it is. */
    private fun previewLine(message: TextMessage): String {
        val preview = com.chencohen.ptt.messaging.MessagePreview.of(message)
        return when (preview.kind) {
            com.chencohen.ptt.messaging.PreviewKind.BURST -> context.getString(R.string.chats_burst)
            com.chencohen.ptt.messaging.PreviewKind.VOICE -> context.getString(R.string.chats_voice)
            com.chencohen.ptt.messaging.PreviewKind.DELETED -> context.getString(R.string.chat_deleted)
            com.chencohen.ptt.messaging.PreviewKind.PRIVATE -> context.getString(R.string.chat_private_message)
            com.chencohen.ptt.messaging.PreviewKind.PICTURE -> context.getString(R.string.media_picture)
            com.chencohen.ptt.messaging.PreviewKind.VIDEO -> context.getString(R.string.media_video)
            com.chencohen.ptt.messaging.PreviewKind.FILE -> context.getString(R.string.media_file)
            com.chencohen.ptt.messaging.PreviewKind.LOCATION -> com.chencohen.ptt.ui.location.locationPreview(context.resources, preview.lengthMs, preview.ends)
            com.chencohen.ptt.messaging.PreviewKind.CALL, com.chencohen.ptt.messaging.PreviewKind.TEXT, com.chencohen.ptt.messaging.PreviewKind.CAPTION -> preview.text
        }
    }

    /**
     * Their safety number changed: "Dana has a new phone", with OK (2026-12-06, hen: one tap, and their chat goes over
     * to the new phone) and Not them?, which opens the chat, where the safety number can be compared.
     */
    override fun keyChanged(contact: Contact) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val id = idOf(contact.user)
        val name = com.chencohen.ptt.messaging.ChatNames.user(messagingState(context).value, contact.user)
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_USER, contact.user)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notify_new_phone_title, name))
            .setContentText(context.getString(R.string.notify_new_phone_body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.notify_new_phone_body)))
            .setContentIntent(open)
            .addAction(
                0, context.getString(R.string.notify_new_phone_ok),
                PendingIntent.getBroadcast(
                    context, id + ACCEPT_OFFSET,
                    Intent(context, NotificationActions::class.java).setAction(ACTION_ACCEPT_KEY).putExtra(EXTRA_USER, contact.user),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .addAction(0, context.getString(R.string.notify_new_phone_not_them), open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        NotificationManagerCompat.from(context).notify(KEY_TAG, id, notification)
    }

    /**
     * Someone joined by this user's invite (2026-12-06, hen): "Dana joined Talk", with Say hi (their chat) and "Not
     * them? Remove", since the link alone lets whoever has it in.
     */
    override fun joined(contact: com.chencohen.ptt.messaging.Contact) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val id = idOf(contact.user)
        val name = contact.name.ifBlank { contact.user }
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_USER, contact.user)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val remove = PendingIntent.getBroadcast(
            context, id + REMOVE_OFFSET,
            Intent(context, NotificationActions::class.java).setAction(ACTION_REMOVE_INVITED).putExtra(EXTRA_USER, contact.user),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = context.getString(R.string.joined_body, contact.user)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.joined_title, name))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.joined_say_hi), open)
            .addAction(0, context.getString(R.string.joined_remove), remove)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        NotificationManagerCompat.from(context).notify(JOINED_TAG, id, notification)
    }

    /** "<user> wants to add you" (2026-12-06, hen: Add someone by email), with Add and Ignore. */
    override fun pairAsked(user: String, displayName: String?) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val id = idOf(user)
        val name = displayName?.takeIf { it.isNotBlank() }?.let { "$it · $user" } ?: user
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_REQUEST).putExtra(EXTRA_USER, user)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun answer(action: String, offset: Int) = PendingIntent.getBroadcast(
            context, id + offset,
            Intent(context, NotificationActions::class.java).setAction(action).putExtra(EXTRA_USER, user),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = context.getString(R.string.asked_body)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.asked_title, name))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.asked_add), answer(ACTION_ADD_ASKED, ADD_OFFSET))
            .addAction(0, context.getString(R.string.asked_ignore), answer(ACTION_IGNORE_ASKED, IGNORE_OFFSET))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        NotificationManagerCompat.from(context).notify(ASKED_TAG, id, notification)
    }

    override fun pairAskAnswered(user: String) {
        NotificationManagerCompat.from(context).cancel(ASKED_TAG, idOf(user))
    }

    /** "<user> added you" after a scan of this phone's code in person (2026-12-06, hen: one scan), with Undo. */
    override fun addedInPerson(contact: com.chencohen.ptt.messaging.Contact) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val id = idOf(contact.user)
        val name = contact.name.ifBlank { contact.user }
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_USER, contact.user)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val undo = PendingIntent.getBroadcast(
            context, id + UNDO_OFFSET,
            Intent(context, NotificationActions::class.java).setAction(ACTION_UNDO_ADDED).putExtra(EXTRA_USER, contact.user),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = context.getString(R.string.added_in_person_body)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.added_in_person_title, name))
            .setContentText(body)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.added_in_person_message), open)
            .addAction(0, context.getString(R.string.added_in_person_undo), undo)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(context).notify(JOINED_TAG, id, notification)
    }

    /** "<owner> added you to <group>": a contact's group this phone joined by itself, with Open and Leave. */
    override fun addedToGroup(group: Group) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val id = idOf(group.chat)
        val state = messagingState(context).value
        val owner = com.chencohen.ptt.messaging.ChatNames.user(state, group.owner)
        val title = group.name.ifBlank { context.getString(R.string.group_unnamed) }
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_USER, group.chat)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val leave = PendingIntent.getBroadcast(
            context, id + LEAVE_OFFSET,
            Intent(context, NotificationActions::class.java).setAction(ACTION_LEAVE_GROUP).putExtra(EXTRA_USER, group.chat).putExtra(EXTRA_GROUP, group.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val others = group.readers.map { it.user }.filter { it != group.owner && it != myUser(context) }
        val body = when (others.size) {
            0 -> context.getString(R.string.added_to_group_body_alone)
            else -> context.getString(R.string.added_to_group_body, others.take(2).joinToString(", ") { com.chencohen.ptt.messaging.ChatNames.user(state, it) })
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.added_to_group_title, owner, title))
            .setContentText(body)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.added_to_group_open), open)
            .addAction(0, context.getString(R.string.added_to_group_leave), leave)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(context).notify(JOINED_TAG, id, notification)
    }

    /** A contact signed back in with this user's invite (2026-12-06, hen): "Dana is back on Talk", with Say hi. */
    override fun cameBack(contact: com.chencohen.ptt.messaging.Contact) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val id = idOf(contact.user)
        val name = contact.name.ifBlank { contact.user }
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_USER, contact.user)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = context.getString(R.string.came_back_body)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.came_back_title, name))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.joined_say_hi), open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(context).notify(JOINED_TAG, id, notification)
    }

    /**
     * Requests for my originals in [chat] that wait (2026-12-06, hen): quietly "Dana asked for the original · it goes
     * up on Wi-Fi or while charging" with Send now and Don't send; with When someone asks › Ask me each time, it asks:
     * On Wi-Fi while charging, Now, No. None left: it goes.
     */
    override fun originalsAsked(chat: String, chatName: String, waiting: List<com.chencohen.ptt.media.WaitingUpload>, askMe: Boolean) {
        val id = idOf(chat)
        if (waiting.isEmpty()) {
            NotificationManagerCompat.from(context).cancel(ORIGINALS_TAG, id)
            return
        }
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val state = messagingState(context).value
        val asker = waiting.flatMap { it.askers }.firstOrNull()?.substringBefore(':')?.let { com.chencohen.ptt.messaging.ChatNames.user(state, it) } ?: chatName
        val title = if (waiting.size == 1) context.getString(R.string.originals_asked_one, asker)
        else context.getString(R.string.originals_asked_many, asker, waiting.size)
        val mb = com.chencohen.ptt.util.ByteSizes.mb(waiting.sumOf { it.bytes })
        val waits = com.chencohen.ptt.media.WaitFor
        val body = context.getString(
            when {
                askMe -> R.string.originals_asked_ask
                !waiting.all { waits.has(it.waitFor, waits.EITHER) } -> R.string.originals_asked_later
                // Saving battery on Wi-Fi: only the charger is missing.
                waiting.none { waits.has(it.waitFor, waits.WIFI) } -> R.string.originals_asked_charging
                else -> R.string.originals_asked_either
            },
            mb,
        )
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_USER, chat)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun answer(action: String, offset: Int) = PendingIntent.getBroadcast(
            context, id + offset,
            Intent(context, NotificationActions::class.java).setAction(action).putExtra(EXTRA_USER, chat),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, if (askMe) CHANNEL else QUIET_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (askMe) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)
        if (askMe) builder.addAction(0, context.getString(R.string.originals_wifi_charging), answer(ACTION_ORIGINALS_LATER, ORIGINALS_LATER_OFFSET))
        builder.addAction(0, context.getString(R.string.originals_send_now), answer(ACTION_ORIGINALS_NOW, ORIGINALS_NOW_OFFSET))
        builder.addAction(0, context.getString(R.string.originals_dont_send), answer(ACTION_ORIGINALS_DECLINE, ORIGINALS_DECLINE_OFFSET))
        NotificationManagerCompat.from(context).notify(ORIGINALS_TAG, id, builder.build())
    }

    /**
     * A "Tell me when" ask fired (2026-12-17, hen; mock notify-read/, "A"): with the chat open and in view, only a soft
     * buzz; else one notification in the chat's style, with the chat's message sound, that opens the chat: "Dana's
     * phone is back · Your 2 messages arrived" (a group: its name, "Your 2 messages reached everyone"), or "Dana read
     * your messages" with the last one's line (a group: who read it first, the group's name above).
     */
    override fun told(notice: com.chencohen.ptt.messaging.TellNotice) {
        if (notice.inView) {
            runCatching {
                context.getSystemService(android.os.Vibrator::class.java)
                    ?.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_TICK))
            }
            return
        }
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val chat = notice.chat
        val state = messagingState(context).value
        val group = Group.idOf(chat)?.let { id -> state.groups.firstOrNull { it.id == id } }
        val chatName = group?.name?.ifBlank { context.getString(R.string.group_unnamed) } ?: com.chencohen.ptt.messaging.ChatNames.user(state, chat)
        val (title, body) = when (notice.kind) {
            com.chencohen.ptt.messaging.TellKind.ARRIVES -> {
                val count = notice.count.coerceAtLeast(1)
                if (group != null) chatName to context.resources.getQuantityString(R.plurals.notify_tell_arrived_group, count, count)
                else context.getString(R.string.notify_tell_back_title, chatName) to context.resources.getQuantityString(R.plurals.notify_tell_arrived, count, count)
            }
            com.chencohen.ptt.messaging.TellKind.READS -> {
                val reader = notice.reader ?: chat
                val name = if (group != null) com.chencohen.ptt.messaging.ChatNames.user(state, reader) else chatName
                Gendered.string(context, if (notice.count > 1) R.string.notify_tell_read_many else R.string.notify_tell_read_one, reader, name) to previewLine(notice.last)
            }
        }
        val id = idOf(chat)
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_USER, chat)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // The chat's message sound (Talk's chime or the phone's), as its messages come.
        val channel = if (state.talkSettings.softMessage) SOFT_CHANNEL else CHANNEL
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .apply { if (group != null && notice.kind == com.chencohen.ptt.messaging.TellKind.READS) setSubText(chatName) }
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        NotificationManagerCompat.from(context).notify(TELL_TAG, id, notification)
    }

    override fun keyAccepted(user: String) {
        NotificationManagerCompat.from(context).cancel(KEY_TAG, idOf(user))
    }

    override fun heardWords(clip: String, text: String) = HeardNotices.words(context, clip, text)

    override fun read(user: String) {
        UrgentRinger.stop(user)
        NotificationManagerCompat.from(context).cancel(TAG, idOf(user))
        // A missed push's notification (TalkNotifications) goes with the chat's texts.
        NotificationManagerCompat.from(context).cancel("talk", idOf(user))
        // A live film's too.
        LiveNotices.over(context, user)
        // And the pushes heard there.
        HeardNotices.clear(context, user)
    }

    companion object {
        /** Reply with a typed or dictated text (Android Auto reads and dictates), without opening the app. */
        fun replyAction(context: Context, user: String, id: Int): NotificationCompat.Action = NotificationCompat.Action.Builder(
            0, context.getString(R.string.notify_reply),
            PendingIntent.getBroadcast(
                context, id,
                Intent(context, NotificationActions::class.java).setAction(ACTION_REPLY).putExtra(EXTRA_USER, user),
                // Mutable: Android puts the typed reply into it.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            ),
        ).addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel(context.getString(R.string.notify_reply_hint)).build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
        /** Stops an urgent text's loud ringing (UrgentRinger); the notification stays. */
        fun stopIntent(context: Context, user: String, id: Int): PendingIntent = PendingIntent.getBroadcast(
            context, id + STOP_OFFSET,
            Intent(context, NotificationActions::class.java).setAction(ACTION_STOP_RING).putExtra(EXTRA_USER, user),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun stopAction(context: Context, user: String, id: Int): NotificationCompat.Action =
            NotificationCompat.Action.Builder(0, context.getString(R.string.notify_stop_ringing), stopIntent(context, user, id))
                .setShowsUserInterface(false).build()
        fun readAction(context: Context, user: String, id: Int): NotificationCompat.Action = NotificationCompat.Action.Builder(
            0, context.getString(R.string.notify_mark_read),
            PendingIntent.getBroadcast(
                context, id + 1,
                Intent(context, NotificationActions::class.java).setAction(ACTION_READ).putExtra(EXTRA_USER, user),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build()

        /** The phone's notification sound (the first channel; a channel's sound can't change afterwards). */
        const val CHANNEL = "messages"
        /**
         * Talk's message sound, res/raw/message_tone.wav (hen picked "e", a soft E4 tone, uncompressed 16-bit 48 kHz mono, 2026-11-23; sound-candidates/ on its branch): the default. A new channel id
         * (2026-11-23, hen: "too alarming"), since a channel's sound can't change; the old one's settings carry over.
         * "_chime" since 2026-12-02: the earlier channels named the sound by a number that went stale (useTalkTone).
         */
        const val SOFT_CHANNEL = "messages_chime"
        /** Texts sent quietly (2026-12-01, hen): in the shade only, no sound, no vibration, no heads-up. */
        const val QUIET_CHANNEL = "messages_quiet"
        /** Someone streams live to this user (2026-12-22, hen; LiveNotices): a channel of its own, so it can be set apart. */
        const val LIVE_CHANNEL = "live_films"
        /**
         * Urgent texts of a contact the user lets through Do Not Disturb (2026-12-01, hen): Talk's message sound, and it
         * breaks through Do Not Disturb (the app has been given the policy access it asks for there).
         */
        const val URGENT_CHANNEL = "messages_urgent_chime"
        private const val URGENT_DND_CHANNEL = "messages_urgent_dnd_chime"
        private const val OLD_URGENT_CHANNEL = "messages_urgent"
        private const val OLD_URGENT_DND_CHANNEL = "messages_urgent_dnd"
        /** Earlier channels whose sound can't change: their settings carry over, then they go. */
        private val OLD_SOFT_CHANNELS = listOf("messages_tone", "messages_calm", "messages_soft")
        const val ACTION_OPEN = "com.chencohen.ptt.OPEN_CHAT"
        /** A live film's notification: its chat, with the film ([EXTRA_FILM], "message/item") on the whole screen over it. */
        const val ACTION_WATCH = "com.chencohen.ptt.WATCH_LIVE"
        const val EXTRA_FILM = "film"
        const val ACTION_REPLY = "com.chencohen.ptt.REPLY"
        const val ACTION_READ = "com.chencohen.ptt.MARK_READ"
        /** The heard pushes' notification was swiped away (HeardNotices). */
        const val ACTION_HEARD_AWAY = "com.chencohen.ptt.HEARD_AWAY"
        const val ACTION_STOP_RING = "com.chencohen.ptt.STOP_RING"
        const val ACTION_REMOVE_INVITED = "com.chencohen.ptt.REMOVE_INVITED"
        const val ACTION_ACCEPT_KEY = "com.chencohen.ptt.ACCEPT_KEY"
        private const val ACCEPT_OFFSET = 8_000_000
        const val JOINED_TAG = "joined"
        /** "Tell me when" (2026-12-17, hen): one per chat, apart from its messages' notification. */
        const val TELL_TAG = "tell"
        const val ASKED_TAG = "asked"
        const val ACTION_OPEN_REQUEST = "com.chencohen.ptt.OPEN_PAIR_REQUEST"
        const val ACTION_ADD_ASKED = "com.chencohen.ptt.ADD_ASKED"
        const val ACTION_IGNORE_ASKED = "com.chencohen.ptt.IGNORE_ASKED"
        const val ACTION_UNDO_ADDED = "com.chencohen.ptt.UNDO_ADDED"
        const val ACTION_LEAVE_GROUP = "com.chencohen.ptt.LEAVE_GROUP"
        const val ORIGINALS_TAG = "originals"
        const val ACTION_ORIGINALS_NOW = "com.chencohen.ptt.ORIGINALS_NOW"
        const val ACTION_ORIGINALS_LATER = "com.chencohen.ptt.ORIGINALS_LATER"
        const val ACTION_ORIGINALS_DECLINE = "com.chencohen.ptt.ORIGINALS_DECLINE"
        private const val ORIGINALS_NOW_OFFSET = 7_500_000
        private const val ORIGINALS_LATER_OFFSET = 7_600_000
        private const val ORIGINALS_DECLINE_OFFSET = 7_700_000
        const val EXTRA_GROUP = "group"
        private const val ADD_OFFSET = 7_100_000
        private const val IGNORE_OFFSET = 7_200_000
        private const val UNDO_OFFSET = 7_300_000
        private const val LEAVE_OFFSET = 7_400_000
        private const val REMOVE_OFFSET = 7_000_000
        /** Request codes of Stop, apart from Reply (id) and Mark as read (id + 1); ids are even, so an odd offset is safe. */
        private const val STOP_OFFSET = 100_001
        const val EXTRA_USER = "user"
        const val KEY_REPLY = "reply"
        private const val TAG = "chat"
        private const val KEY_TAG = "key"
        private const val MAX_LINES = 7

        /** Even ids, so a conversation's Mark as read (id + 1) never meets another's; a missed push's too (NoticeRules). */
        private fun idOf(user: String): Int = com.chencohen.ptt.talk.NoticeRules.chatId(user)

        private fun urgentChannel(context: Context, id: String, bypass: Boolean, old: NotificationChannel? = null) =
            NotificationChannel(id, context.getString(R.string.notify_channel_urgent), old?.importance ?: NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.notify_channel_urgent_description)
                useTalkTone(context, old)
                // Only an app given Do Not Disturb access can set this; a channel's setting can't change afterwards.
                if (bypass) setBypassDnd(true)
            }

        /**
         * The urgent texts' channel: one that breaks through Do Not Disturb once the app has its access (given after the
         * first channel was made: a new one, as a channel can't change).
         */
        fun urgentChannelId(context: Context): String {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.isNotificationPolicyAccessGranted) return URGENT_CHANNEL
            if (manager.getNotificationChannel(URGENT_CHANNEL)?.canBypassDnd() != false) return URGENT_CHANNEL
            if (manager.getNotificationChannel(URGENT_DND_CHANNEL) == null) manager.createNotificationChannel(urgentChannel(context, URGENT_DND_CHANNEL, bypass = true))
            return URGENT_DND_CHANNEL
        }

        fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.notify_channel_phone), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = context.getString(R.string.notify_channel_description) }
            manager.createNotificationChannel(channel)
            val old = OLD_SOFT_CHANNELS.firstNotNullOfOrNull { manager.getNotificationChannel(it) }
            val soft = NotificationChannel(SOFT_CHANNEL, context.getString(R.string.notify_channel), old?.importance ?: NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.notify_channel_description)
                useTalkTone(context, old)
            }
            manager.createNotificationChannel(soft)
            manager.createNotificationChannel(
                NotificationChannel(QUIET_CHANNEL, context.getString(R.string.notify_channel_quiet), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.notify_channel_quiet_description)
                    setSound(null, null)
                    enableVibration(false)
                },
            )
            manager.createNotificationChannel(
                NotificationChannel(LIVE_CHANNEL, context.getString(R.string.notify_channel_live), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.notify_channel_live_description)
                    useTalkTone(context, null)
                },
            )
            // With Do Not Disturb access the one in use was the _dnd channel where there was one: its settings carry over.
            val access = manager.isNotificationPolicyAccessGranted
            val oldUrgent = (if (access) listOf(OLD_URGENT_DND_CHANNEL, OLD_URGENT_CHANNEL) else listOf(OLD_URGENT_CHANNEL, OLD_URGENT_DND_CHANNEL))
                .firstNotNullOfOrNull { manager.getNotificationChannel(it) }
            manager.createNotificationChannel(urgentChannel(context, URGENT_CHANNEL, bypass = access, old = oldUrgent))
            (OLD_SOFT_CHANNELS + OLD_URGENT_CHANNEL + OLD_URGENT_DND_CHANNEL)
                .forEach { id -> if (manager.getNotificationChannel(id) != null) manager.deleteNotificationChannel(id) }
        }
    }
}

/**
 * Gives a new channel Talk's own sound (res/raw/message_tone.wav) and carries over what the user set on [old], the
 * channel it takes over from. Every incoming notification of Talk's sounds like this (2026-12-02, hen), and a channel's
 * sound can't change once made, so each needs a channel id of its own.
 *
 * The sound is named, not numbered, because resource numbers change between builds and a channel's sound can't
 * (2026-12-02).
 */
internal fun NotificationChannel.useTalkTone(context: Context, old: NotificationChannel?) {
    // The notification volume (USAGE_NOTIFICATION), so Do Not Disturb, silent and vibrate apply as for any app.
    setSound(
        android.net.Uri.parse("android.resource://${context.packageName}/raw/message_tone"),
        android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build(),
    )
    if (old != null) {
        enableVibration(old.shouldVibrate())
        old.vibrationPattern?.let { vibrationPattern = it }
        setShowBadge(old.canShowBadge())
        lockscreenVisibility = old.lockscreenVisibility
    }
}

/** Reply and Mark as read, from a notification: done with a short connection, then the notification goes. */
class NotificationActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val user = intent.getStringExtra(Notifications.EXTRA_USER) ?: return
        // Stop on a loudly ringing urgent text, or it swiped away: only the sound stops.
        if (intent.action == Notifications.ACTION_STOP_RING) {
            UrgentRinger.stop(user)
            return
        }
        if (intent.action == Notifications.ACTION_HEARD_AWAY) {
            HeardNotices.clear(context, user)
            return
        }
        val app = context.applicationContext as TalkApp
        val pending = BroadcastHold(goAsync(), app.scope)
        val answers = setOf(Notifications.ACTION_ADD_ASKED, Notifications.ACTION_IGNORE_ASKED, Notifications.ACTION_UNDO_ADDED, Notifications.ACTION_LEAVE_GROUP)
        if (intent.action in answers) {
            val action = intent.action
            app.scope.launch {
                runCatching {
                    when (action) {
                        Notifications.ACTION_ADD_ASKED -> answerPairFromNotification(app, user, add = true)
                        Notifications.ACTION_IGNORE_ASKED -> answerPairFromNotification(app, user, add = false)
                        Notifications.ACTION_UNDO_ADDED -> undoAddedFromNotification(app, user)
                        Notifications.ACTION_LEAVE_GROUP -> intent.getStringExtra(Notifications.EXTRA_GROUP)?.let { leaveGroupFromNotification(app, it) }
                    }
                }
                val tag = if (action == Notifications.ACTION_ADD_ASKED || action == Notifications.ACTION_IGNORE_ASKED) Notifications.ASKED_TAG else Notifications.JOINED_TAG
                NotificationManagerCompat.from(app).cancel(tag, com.chencohen.ptt.talk.NoticeRules.chatId(user))
                pending.finish()
            }
            return
        }
        // My originals someone asked for (2026-12-06, hen): now, on Wi-Fi while charging, or not.
        val originals = setOf(Notifications.ACTION_ORIGINALS_NOW, Notifications.ACTION_ORIGINALS_LATER, Notifications.ACTION_ORIGINALS_DECLINE)
        if (intent.action in originals) {
            val action = intent.action
            NotificationManagerCompat.from(app).cancel(Notifications.ORIGINALS_TAG, com.chencohen.ptt.talk.NoticeRules.chatId(user))
            app.scope.launch {
                runCatching {
                    answerOriginalsFromNotification(
                        app, user, now = action == Notifications.ACTION_ORIGINALS_NOW, decline = action == Notifications.ACTION_ORIGINALS_DECLINE,
                    )
                }
                pending.finish()
            }
            return
        }
        if (intent.action == Notifications.ACTION_REMOVE_INVITED) {
            app.scope.launch {
                val name = intent.getStringExtra(Notifications.EXTRA_USER).orEmpty()
                val done = runCatching { removeInvitedFromNotification(app, user) }
                NotificationManagerCompat.from(app).cancel(Notifications.JOINED_TAG, com.chencohen.ptt.talk.NoticeRules.chatId(user))
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    val words = if (done.isSuccess) app.getString(R.string.joined_removed, name)
                    else app.getString(R.string.joined_remove_failed, name, done.exceptionOrNull()?.message.orEmpty())
                    android.widget.Toast.makeText(app, words, android.widget.Toast.LENGTH_LONG).show()
                }
                pending.finish()
            }
            return
        }
        app.scope.launch {
            try {
                when (intent.action) {
                    Notifications.ACTION_REPLY -> {
                        val body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifications.KEY_REPLY)?.toString()?.trim()
                        if (!body.isNullOrEmpty()) {
                            // The floating chat was dismissed for it: my reply keeps the conversation going.
                            QuickReplyWindow.sent(user)
                            replyFromNotification(app, user, body)
                        }
                    }
                    Notifications.ACTION_READ -> markReadFromNotification(app, user)
                    Notifications.ACTION_ACCEPT_KEY -> acceptKeyFromNotification(app, user)
                }
            } finally {
                Notifications(app).read(user)
                pending.finish()
            }
        }
    }
}

/**
 * A notification action's hold on its broadcast (goAsync): finished when its work is done, or after [HOLD_MS] at most,
 * the work going on after it. Android calls a broadcast that isn't finished in 10 s an ANR and kills the app
 * (2026-12-23, hen's S25, "Talk isn't responding": Mark as read waited in Messaging.wake(), which keeps /ws for up to
 * 20 s and while a push plays; the read itself had gone out at once).
 */
internal class BroadcastHold(private val result: android.content.BroadcastReceiver.PendingResult, scope: kotlinx.coroutines.CoroutineScope) {
    private val done = java.util.concurrent.atomic.AtomicBoolean(false)
    private val timer = scope.launch {
        kotlinx.coroutines.delay(HOLD_MS)
        if (!done.get()) android.util.Log.i("NotificationActions", "still working after $HOLD_MS ms: the broadcast is finished, the work goes on")
        finish()
    }

    fun finish() {
        if (!done.compareAndSet(false, true)) return
        timer.cancel()
        result.finish()
    }

    private companion object {
        /** Under the system's 10 s, with room for a slow phone. */
        const val HOLD_MS = 7_000L
    }
}
