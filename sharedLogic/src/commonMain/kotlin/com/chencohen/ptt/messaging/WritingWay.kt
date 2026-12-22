package com.chencohen.ptt.messaging

/**
 * How I write in a chat (2026-12-21, hen: "make it togglable. the old way we used the textbox, like in main. and the
 * new way." and "togglable in menu"): one switch for the whole app ([PttSettings.draftBubble], off by default since 2026-12-22), in the
 * chat's options. [BUBBLE], the new way: one bar (the Write pill, Push in its middle) and my draft as a bubble at the
 * chat's end ([MyDraft]); [BOX], the old way: the writing box under the chat is the field I type in, the Push row
 * under it.
 */
enum class WritingWay {
    BUBBLE, BOX;

    companion object {
        /**
         * Which a surface shows: [bubble], the switch; [surfaceLifts], whether this surface can have my draft as a
         * bubble at all (the chat screen and the floating chat, in a chat I can write in; not the Talk tab, nor the
         * floating bar's merged card).
         */
        fun of(bubble: Boolean, surfaceLifts: Boolean): WritingWay = if (bubble && surfaceLifts) BUBBLE else BOX
    }
}
