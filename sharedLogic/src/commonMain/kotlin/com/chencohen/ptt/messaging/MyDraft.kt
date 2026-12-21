package com.chencohen.ptt.messaging

/**
 * My own draft as a bubble at the chat's end (2026-12-21, hen: "on textbox focus the text box will move to act as a
 * bubble live typing and enter will send the message and transition it as a message"; then "the textbox should be
 * placed in chat only when typing a message, otherwise it will stay below the chat as now", and "the textbox should be
 * automatically sized as if the message was already sent so when sending the less movements there is").
 *
 * The box travels into it as it takes the focus, and back down left empty (2026-12-21, hen: "the textbox should move
 * from bar into a new bubble when focusing", "i want less movements between editing and sending").
 *
 * [text] is what is written in it (or my push's words while I hold Push) and [caret] where its caret is (start to
 * end); [sending]: the words just sent from it, until their message is in the chat; [open]: it shows even empty (the
 * box focused). It is drawn as my live typing is seen (the same bubble, a light fill and outline in my colour), so on
 * Send the message takes the draft's very row ([ChatRows]: the message's row keeps the draft's key) and nothing moves;
 * the next draft, when there is one, is a row of its own under it.
 */
data class MyDraft(val text: String, val caret: Pair<Int, Int>? = null, val sending: String? = null, val open: Boolean = false) {
    /** What the draft's bubble says now: the words on their way, else what is written ("" empty and [open]); null: no bubble. */
    val shown: String? get() = sending ?: text.takeIf { it.isNotEmpty() || open }

    companion object {
        /** The key of my draft's row: a new one after each message it became, so the next draft is a row of its own. */
        fun key(generation: Int): String = "mine/$generation"

        /**
         * Whether [message], come after the rows were last worked out, is the message my draft became: mine, a plain text
         * (no push, call, picture or face), saying what the draft's bubble said ([was], as [shown]), spaces at its ends aside.
         */
        fun becomes(message: TextMessage, was: String?): Boolean =
            was != null && message.outgoing && !message.deleted && message.clip == null && message.call == null && message.media == null &&
                message.face <= 0 && message.body.trim() == was.trim() && message.body.isNotBlank()
    }
}
