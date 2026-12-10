package com.chencohen.ptt.messaging

/** A chat's own on/off switch in TalkSettings, a set of the chats it is on for ([ChatSwitches]). */
enum class ChatSwitch {
    /** Notify only (TalkSettings.notifyOnly). */
    NOTIFY_ONLY,

    /** A contact's urgent pushes play through Do Not Disturb (urgentThroughDnd). */
    URGENT_THROUGH_DND,

    /** A contact's urgent texts ring loudly (urgentLoud; [UrgentRing]): only with [URGENT_THROUGH_DND] on. */
    URGENT_LOUD,

    /** Its shared videos wait until the chat opens: Download videos at once turned off (videosLater). */
    VIDEOS_LATER,

    /** Push-to-talk voice stays as messages (keepVoice). */
    KEEP_VOICE,

    /** Push-to-video stays as messages (keepVideo). */
    KEEP_VIDEO,

    /** Both live becomes a call by itself (bothLiveCall). */
    BOTH_LIVE_CALL,
}

/**
 * A chat's switches read and set (refactor step 8: each contact and group page wrote `copy(x = if (on) x + chat else
 * x - chat)` itself; iOS's pages will set the same).
 */
object ChatSwitches {
    fun isOn(settings: TalkSettings, switch: ChatSwitch, chat: String): Boolean = chat in setOf(settings, switch)

    /** [settings] with [switch] [on] for [chat]. */
    fun with(settings: TalkSettings, switch: ChatSwitch, chat: String, on: Boolean): TalkSettings {
        val now = setOf(settings, switch).let { if (on) it + chat else it - chat }
        return when (switch) {
            ChatSwitch.NOTIFY_ONLY -> settings.copy(notifyOnly = now)
            // Off takes Ring loudly with it; Ring loudly on turns it on (one needs the other: UrgentRing.ringsLoud).
            ChatSwitch.URGENT_THROUGH_DND -> settings.copy(urgentThroughDnd = now, urgentLoud = if (on) settings.urgentLoud else settings.urgentLoud - chat)
            ChatSwitch.URGENT_LOUD -> settings.copy(urgentLoud = now, urgentThroughDnd = if (on) settings.urgentThroughDnd + chat else settings.urgentThroughDnd)
            ChatSwitch.VIDEOS_LATER -> settings.copy(videosLater = now)
            ChatSwitch.KEEP_VOICE -> settings.copy(keepVoice = now)
            ChatSwitch.KEEP_VIDEO -> settings.copy(keepVideo = now)
            ChatSwitch.BOTH_LIVE_CALL -> settings.copy(bothLiveCall = now)
        }
    }

    /** [settings] with [chat]'s own Live typing switch [on] (it then no longer follows Settings › Privacy's). */
    fun withLiveTyping(settings: TalkSettings, chat: String, on: Boolean): TalkSettings =
        settings.copy(liveTypingFor = settings.liveTypingFor + (chat to on))

    /**
     * [settings] with [chat]'s own Show I've read [on] or off; on, it is kept in readKnown, so it goes on showing when
     * Settings' default for new chats is off.
     */
    fun withShowRead(settings: TalkSettings, chat: String, on: Boolean): TalkSettings =
        if (on) settings.copy(hideRead = settings.hideRead - chat, readKnown = settings.readKnown + chat) else settings.copy(hideRead = settings.hideRead + chat)

    /** [settings] with [chat]'s own My pushes as text: [on], or null for As in Settings. */
    fun withPushWords(settings: TalkSettings, chat: String, on: Boolean?): TalkSettings =
        settings.copy(pushWordsFor = if (on == null) settings.pushWordsFor - chat else settings.pushWordsFor + (chat to on))

    /** [settings] with [chat]'s own Speech language [choice] (a [com.chencohen.ptt.talk.SpeechLanguage] code; null: As in Settings). */
    fun withSpeechLanguage(settings: TalkSettings, chat: String, choice: String?): TalkSettings =
        settings.copy(speechLanguageFor = if (choice == null) settings.speechLanguageFor - chat else settings.speechLanguageFor + (chat to choice))

    private fun setOf(settings: TalkSettings, switch: ChatSwitch): Set<String> = when (switch) {
        ChatSwitch.NOTIFY_ONLY -> settings.notifyOnly
        ChatSwitch.URGENT_THROUGH_DND -> settings.urgentThroughDnd
        ChatSwitch.URGENT_LOUD -> settings.urgentLoud
        ChatSwitch.VIDEOS_LATER -> settings.videosLater
        ChatSwitch.KEEP_VOICE -> settings.keepVoice
        ChatSwitch.KEEP_VIDEO -> settings.keepVideo
        ChatSwitch.BOTH_LIVE_CALL -> settings.bothLiveCall
    }
}
