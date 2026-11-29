package com.chencohen.ptt.talk.live

import com.chencohen.ptt.talk.OwnTalk
import com.chencohen.ptt.talk.TalkPhase
import com.chencohen.ptt.talk.TalkUiState

/**
 * What the Talk button says under it (refactor step 1, hen: "every usable code from android and ios should be in
 * shared logic"): from this phone's own talking in the chat, else who talks there as the chat shows them
 * (ChatLive.onScreen: them rather than my other phone, P10). The screens only put it in words.
 */
sealed interface TalkLine {
    /** Nothing to say: nobody talks (2026-11-22, hen: no "Hold the button" text), or my push still connects. */
    data object None : TalkLine
    data object Requesting : TalkLine
    data object Live : TalkLine
    data class Busy(val user: String) : TalkLine
    data object NoMic : TalkLine
    data object Refused : TalkLine
    data object Offline : TalkLine
    data object VoiceMessage : TalkLine
    /** My other phone talks here. */
    data object OtherPhone : TalkLine
    data class Someone(val user: String) : TalkLine

    companion object {
        fun of(chat: String, talk: TalkUiState, inputs: LiveInputs): TalkLine {
            val own = talk.own?.takeIf { it.chat == chat }
            if (own != null) return when (own.phase) {
                // Waiting for the chat's room: shown without words (2026-11-27, hen), where the push itself shows.
                TalkPhase.REQUESTING -> if (own.connecting) None else Requesting
                TalkPhase.TALKING -> Live
                TalkPhase.BUSY -> Busy(own.busyWith.orEmpty())
                // The room couldn't be reached, or was lost: no words either, one short buzz.
                TalkPhase.REFUSED -> when (own.refusal) {
                    OwnTalk.MIC -> NoMic
                    OwnTalk.ROOM -> None
                    else -> Refused
                }
                TalkPhase.OFFLINE -> Offline
                TalkPhase.VOICE -> VoiceMessage
            }
            val talker = ChatLive.of(chat, talk, inputs).onScreen ?: return None
            return if (talker.user == inputs.me.user) OtherPhone else Someone(talker.user)
        }
    }
}
