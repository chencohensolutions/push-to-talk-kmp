package com.chencohen.ptt.media.live

import com.chencohen.ptt.messaging.ClipKind
import com.chencohen.ptt.messaging.MessagePreview
import com.chencohen.ptt.messaging.PreviewKind
import com.chencohen.ptt.messaging.ReplyRef
import com.chencohen.ptt.messaging.TextMessage

/**
 * One comment over a live film: [user] wrote it ("" me), [kind] and [text] as a chat row says it. [answers]: whose
 * comment it answers ("" mine), null: it is to everyone. [spoken]: a push's words. [first] and [last] of its writer's run.
 */
data class LiveComment(
    val id: String, val user: String, val kind: PreviewKind, val text: String, val answers: String? = null, val spoken: Boolean = false,
    val first: Boolean = true, val last: Boolean = true,
) {
    val mine: Boolean get() = user.isEmpty()
}

object LiveComments {
    /**
     * The film's comments: the replies in its thread, oldest first, the latest [MOST]. A push isn't one, it shows by itself.
     * The message that went with the film is before them all, as its writer's first (hen, 2026-12-26).
     */
    fun of(messages: List<TextMessage>, film: String): List<LiveComment> {
        val all = messages.filter { m -> m.replyTo?.id == film && !m.deleted && m.call == null && m.clip?.kind != ClipKind.BURST }
        val writers = all.associate { it.id to writer(it) }
        val own = messages.firstOrNull { it.id == film && !it.deleted && !it.covered && !it.media?.caption.isNullOrBlank() }
        val shown = (listOfNotNull(own) + all.sortedBy { it.at }).takeLast(MOST)
        return shown.mapIndexed { i, m ->
            val user = writer(m)
            val said = MessagePreview.of(m)
            LiveComment(
                m.id, user, said.kind, said.text, m.replyTo?.comment?.takeIf { it.isNotEmpty() }?.let { writers[it] }, m.voice != null,
                first = i == 0 || writer(shown[i - 1]) != user, last = i == shown.lastIndex || writer(shown[i + 1]) != user,
            )
        }
    }

    /**
     * The film a push said since [since] in this chat was said to: its words are a comment on it (hen, 2026-12-28: "it should
     * sent as a reply"). The newest that was live meanwhile; null: none was. One said to be live for half a day is a phone
     * that died while filming.
     */
    fun filmed(messages: List<TextMessage>, since: Long): ReplyRef? = messages.filter { !it.deleted }.sortedByDescending { it.at }.firstNotNullOfOrNull { m ->
        m.media?.items?.lastOrNull { item ->
            item.live?.let { (it.endedAt == 0L || it.endedAt >= since) && maxOf(it.startedAt, m.at) > since - LONGEST_MS } == true
        }?.let { ReplyRef(m.id, it.id) }
    }

    private fun writer(m: TextMessage): String = if (m.outgoing) "" else m.author ?: m.user

    const val MOST = 100
    private const val LONGEST_MS = 12 * 3_600_000L
}

/**
 * Whether the comments show over the film, and what was missed (hen, 2026-12-24). Two ways to be gone: **away**, for now
 * (a tap on the picture, or [QUIET_MS] with nothing new), until the next comment; and **[hidden]**, by the button, until it is
 * tapped again, when a new one only marks the button. Scrolled [back], or a [finger] on them, nothing moves by itself.
 * [missed] came where it isn't seen, the newest of them [from] (a user, null: none).
 */
data class CommentView(
    val hidden: Boolean = false,
    val until: Long = 0,
    val back: Boolean = false,
    val finger: Boolean = false,
    val writing: Boolean = false,
    val touchedAt: Long = 0,
    val cameAt: Long = 0,
    val missed: Int = 0,
    val from: String? = null,
) {
    fun seen(now: Long): Boolean = writing || !hidden && (finger || back) || now < until

    /** A comment came from [user] ("" me). */
    fun came(user: String, now: Long): CommentView = when {
        // Mine is seen to have gone, for a moment.
        hidden && !writing -> if (user.isEmpty()) copy(until = now + SENT_MS) else copy(missed = missed + 1, from = user)
        back || finger -> if (user.isEmpty()) atNewest(now).copy(cameAt = now) else copy(missed = missed + 1, from = user, cameAt = now)
        else -> atNewest(now).copy(cameAt = now)
    }

    /** The button: hides what is seen, and shows what isn't, at the newest. */
    fun button(now: Long): CommentView =
        if (!hidden && seen(now)) copy(hidden = true, until = 0, back = false, finger = false, missed = 0, from = null) else copy(hidden = false).atNewest(now)

    /** A tap on the picture sends them away, but not one just come: it wasn't read yet. */
    fun pictureTapped(now: Long): CommentView = if (writing || now - cameAt < FRESH_MS) this else away()

    /** Away for now: tapped, or pulled down past the newest. */
    fun away(): CommentView = if (writing) this else copy(until = 0, back = false, finger = false, missed = 0, from = null)

    /** Scrolled away from the newest, or to it. */
    fun scrolled(back: Boolean, now: Long): CommentView = when {
        back == this.back -> this
        back -> copy(back = true, touchedAt = now)
        else -> atNewest(now)
    }

    fun finger(on: Boolean, now: Long): CommentView =
        copy(finger = on, touchedAt = now, until = if (hidden) until else maxOf(until, now + QUIET_MS)).let { if (on || it.back) it else it.copy(missed = 0, from = null) }

    fun writing(on: Boolean, now: Long): CommentView = if (on == writing) this else atNewest(now).copy(writing = on, until = if (hidden) 0 else now + QUIET_MS)

    /** Time passes: scrolled back and left alone, they return to the newest. */
    fun tick(now: Long): CommentView = if (back && !finger && !writing && now - touchedAt >= BACK_MS) atNewest(now) else this

    private fun atNewest(now: Long) = copy(back = false, finger = false, missed = 0, from = null, until = if (hidden) until else now + QUIET_MS)

    companion object {
        const val QUIET_MS = 15_000L
        const val BACK_MS = 20_000L
        const val FRESH_MS = 1_000L
        const val SENT_MS = 4_000L
    }
}

/**
 * How a comment's bubble keeps its white words readable over what is under it (Fable's measures: 5 to 1 on noon sand, 10 to 1 on
 * a night's crowd). [deeper]: how much darker than the chat's colour, [alpha]: how solid; the words themselves are always solid
 * (hen, 2026-12-24).
 */
data class CommentShade(val deeper: Float, val alpha: Float) {
    companion object {
        /** [light]: how bright the picture under them is, 0 to 1. */
        fun over(light: Float): CommentShade {
            val t = ((light - 0.25f) / 0.35f).coerceIn(0f, 1f)
            return CommentShade(0.1f + 0.3f * t, 0.55f + 0.2f * t)
        }
    }
}
