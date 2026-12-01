package com.chencohen.ptt.messaging

import com.chencohen.ptt.util.SyncLock
import com.chencohen.ptt.util.locked

/** Where a message's notification went ([QuickReplyHold.arrive]). */
enum class MessagePlace {
    /** A push woke the phone and plays over the lock screen: held, posted silently when it is over ([QuickReplyHold.wokenOver]). */
    HELD_WHILE_WOKEN,

    /** The quick reply window opened on it: held, and its sound plays (only the message that opens the window sounds). */
    WINDOW_OPENED,

    /** The window has it already (more in the chat shown, or waiting its turn): held, quietly. */
    WINDOW_HAS_IT,

    /** The notification as always: the window off, not allowed, the chat open in front, the screen off. */
    SHADE,
}

/**
 * The messages the quick reply window and a woken push hold back from the shade (refactor step 8, second sweep: Android's
 * Notifications kept the maps and the rule, 2026-11-23, hen: the window takes the message when it shows it, then no
 * notification, only its sound; one is posted, silently, if the window closes without a reply). [T] is the platform's
 * notification content for a chat. Safe from any thread.
 */
class QuickReplyHold<T : Any> {
    private val lock = SyncLock()
    private val held = HashMap<String, T>()
    private val wokenHeld = HashMap<String, T>()

    /**
     * A message came into [chat] with [notice], its notification's content: held while a woken push plays ([woken]),
     * else as the window takes it ([window], asked only then: QuickReply's step).
     */
    fun arrive(chat: String, notice: T, woken: Boolean, window: () -> QuickReply.Step): MessagePlace {
        if (woken) {
            lock.locked { wokenHeld[chat] = notice }
            return MessagePlace.HELD_WHILE_WOKEN
        }
        val step = window()
        if (step == QuickReply.Step.None) return MessagePlace.SHADE
        lock.locked { held[chat] = notice }
        return if (step is QuickReply.Step.Show) MessagePlace.WINDOW_OPENED else MessagePlace.WINDOW_HAS_IT
    }

    /** The window let [chat] go unanswered: its notification to post now, silently (null: nothing held). */
    fun unanswered(chat: String): T? = lock.locked { held.remove(chat) }

    /** [chat] was answered or opened from the window: nothing to post. */
    fun answered(chat: String) {
        lock.locked { held.remove(chat) }
    }

    /** The woken push is over: every message held meanwhile, to post silently. */
    fun wokenOver(): Map<String, T> = lock.locked { wokenHeld.toMap().also { wokenHeld.clear() } }
}

/**
 * Whether the chat the quick reply window shows was answered (a reply, a push, a call, the chat opened): then nothing is
 * posted for it when the window leaves it; else its held messages go to the shade silently ([QuickReplyHold.unanswered]).
 * The window's one flag, its rules here (refactor step 8, second sweep).
 */
class QuickReplyAnswer {
    var answered: Boolean = false
        private set

    /** Answered: written, talked, called or opened from the window, or opened as the chat itself. */
    fun answer() {
        answered = true
    }

    /** More came into the chat shown: unanswered again. */
    fun more() {
        answered = false
    }

    /** The window switches from [from] to [to]: the chat left unanswered (to notify silently), or null. */
    fun switching(from: String?, to: String): String? {
        val left = from?.takeIf { it != to && !answered }
        answered = false
        return left
    }

    /** The window closes on [leaving]: the chat left unanswered (to notify silently), or null. */
    fun closing(leaving: String?): String? = leaving?.takeIf { !answered }

    /** The window is gone: nothing shown, nothing answered. */
    fun gone() {
        answered = false
    }
}
