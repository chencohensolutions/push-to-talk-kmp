package com.chencohen.ptt.ui.contacts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.ChatOption
import com.chencohen.ptt.messaging.ChatOptions
import com.chencohen.ptt.messaging.ChatSwitch
import com.chencohen.ptt.messaging.ChatSwitches
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.talk.SpeechLanguage
import com.chencohen.ptt.talk.SpeechLanguages
import com.chencohen.ptt.ui.settings.PickRow
import com.chencohen.ptt.ui.style.InfoRow
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.talk.ChoiceRow
import com.chencohen.ptt.ui.talk.SwitchRow

/**
 * What a contact's or a group's page lets you choose for the chat (2026-12-06, hen: the settings reorganization, from
 * fifteen cards to a few groups): What <name> sees and When <name> sends to me, named as in the chat's menu so a switch
 * is found in the same place in both; This chat on this phone; Pictures and videos. Every switch of the chat's menu is
 * here too. A list of choices is one row showing the chosen one. [user] is the contact (null: a group, which has no
 * status, battery or urgent rows).
 */
@Composable
internal fun ChatPageGroups(
    chat: String,
    user: String?,
    name: String,
    talk: TalkSettings,
    set: (TalkSettings) -> Unit,
    openStatusSettings: () -> Unit,
    openColors: () -> Unit,
    /** The urgent rows (a contact only): their switches go through the page's own actions. */
    urgent: @Composable () -> Unit = {},
    /** The chat's storage, under Pictures and videos. */
    storage: @Composable () -> Unit = {},
) {
    val now = System.currentTimeMillis()
    fun option(option: ChatOption, on: Boolean) = set(ChatOptions.set(talk, chat, option, on, System.currentTimeMillis()))
    val view = ChatOptions.view(talk, chat, now, 0)

    SectionTitle(stringResource(R.string.chat_page_they_see, name))
    SettingsCard {
        Box(Modifier.testTag("chat-page-live-typing")) {
            SwitchRow(stringResource(R.string.chat_option_live_typing), stringResource(R.string.settings_live_typing_body), view.liveTyping) { option(ChatOption.LIVE_TYPING, it) }
        }
        RowDivider()
        Box(Modifier.testTag("chat-page-show-read")) {
            SwitchRow(stringResource(R.string.chat_option_show_read), null, view.showRead) { option(ChatOption.SHOW_READ, it) }
        }
        if (user != null) {
            RowDivider()
            SwitchRow(stringResource(R.string.chat_option_home), stringResource(R.string.status_share_home_body, name), view.shareHome) { option(ChatOption.SHARE_HOME, it) }
            if (view.shareHome && talk.homeWifi.isEmpty()) {
                RowDivider()
                InfoRow(stringResource(R.string.status_no_home_wifi), null, onClick = openStatusSettings)
            }
            RowDivider()
            SwitchRow(stringResource(R.string.chat_option_driving), stringResource(R.string.status_share_driving_body, name), view.shareDriving) { option(ChatOption.SHARE_DRIVING, it) }
            RowDivider()
            // Share my battery (2026-11-30, hen; off by default: only this chat gets it).
            SwitchRow(stringResource(R.string.chat_page_battery), com.chencohen.ptt.genderedString(R.string.battery_share_body, user), user in talk.batteryShare) { on ->
                set(talk.copy(batteryShare = if (on) talk.batteryShare + user else talk.batteryShare - user))
            }
        }
        RowDivider()
        // Tell them when I mute them (2026-11-29, hen): as Settings › Privacy (the default), always, or never.
        val own = talk.tellMutedFor[chat]
        fun chooseMuted(value: Boolean?) = set(talk.copy(tellMutedFor = if (value == null) talk.tellMutedFor - chat else talk.tellMutedFor + (chat to value)))
        val followWords = stringResource(if (talk.tellMuted) R.string.contact_tell_muted_follow_on else R.string.contact_tell_muted_follow_off)
        PickRow(
            com.chencohen.ptt.genderedString(R.string.chat_page_muted, user),
            when (own) {
                null -> stringResource(R.string.media_original_videos_follow)
                true -> stringResource(R.string.contact_tell_muted_on)
                false -> stringResource(R.string.contact_tell_muted_off)
            },
            "chat-page-tell-muted",
        ) { close ->
            ChoiceRow(stringResource(R.string.media_original_videos_follow), followWords, own == null) { chooseMuted(null); close() }
            ChoiceRow(stringResource(R.string.contact_tell_muted_on), null, own == true) { chooseMuted(true); close() }
            ChoiceRow(stringResource(R.string.contact_tell_muted_off), null, own == false) { chooseMuted(false); close() }
        }
    }

    SectionTitle(com.chencohen.ptt.genderedString(R.string.chat_options_from, user, name))
    SettingsCard {
        // When I'm away (the plan's "Background delivery"): Play aloud (the default) or Notify only.
        val notifyOnly = chat in talk.notifyOnly
        fun away(on: Boolean) = set(ChatSwitches.with(talk, ChatSwitch.NOTIFY_ONLY, chat, on))
        PickRow(
            stringResource(R.string.talk_away_title),
            stringResource(if (notifyOnly) R.string.talk_away_notify else R.string.talk_away_play),
            "chat-page-away",
        ) { close ->
            ChoiceRow(stringResource(R.string.talk_away_play), stringResource(R.string.talk_away_play_body), !notifyOnly) { away(false); close() }
            RowDivider()
            ChoiceRow(stringResource(R.string.talk_away_notify), stringResource(R.string.talk_away_notify_body), notifyOnly) { away(true); close() }
        }
        if (user == null) {
            // A group: its members' battery, home and driving on their faces in the header, as each shares them with
            // me in our own chat (2026-12-06, hen: "enabled by default").
            RowDivider()
            // Always (the default), the battery only at 15% or less (2026-12-06, hen), or off.
            val facesOn = talk.groupFaces(chat)
            val facesLow = chat in talk.groupFacesLow
            fun faces(on: Boolean, low: Boolean) = set(talk.copy(
                groupFacesOff = if (on) talk.groupFacesOff - chat else talk.groupFacesOff + chat,
                groupFacesLow = if (low) talk.groupFacesLow + chat else talk.groupFacesLow - chat,
            ))
            PickRow(
                stringResource(R.string.group_faces),
                stringResource(
                    when {
                        !facesOn -> R.string.group_faces_off
                        facesLow -> R.string.group_faces_low
                        else -> R.string.group_faces_always
                    },
                ),
                "chat-page-group-faces",
            ) { close ->
                ChoiceRow(stringResource(R.string.group_faces_always), stringResource(R.string.group_faces_body), facesOn && !facesLow) { faces(true, false); close() }
                ChoiceRow(stringResource(R.string.group_faces_low), stringResource(R.string.group_faces_low_body), facesOn && facesLow) { faces(true, true); close() }
                ChoiceRow(stringResource(R.string.group_faces_off), null, !facesOn) { faces(false, false); close() }
            }
        }
        if (user != null) {
            RowDivider()
            urgent()
            RowDivider()
            SwitchRow(com.chencohen.ptt.genderedString(R.string.battery_header, user), stringResource(R.string.battery_header_body), user in talk.batteryHeader) { on ->
                set(talk.copy(batteryHeader = if (on) talk.batteryHeader + user else talk.batteryHeader - user))
            }
            RowDivider()
            SwitchRow(com.chencohen.ptt.genderedString(R.string.battery_save, user), stringResource(R.string.battery_save_body), talk.savesBatteryOf(user)) { on ->
                set(talk.copy(saveBatteryOff = if (on) talk.saveBatteryOff - user else talk.saveBatteryOff + user))
            }
        }
    }

    SectionTitle(stringResource(R.string.chat_page_this_chat))
    SettingsCard {
        // Show talk button (2026-12-04, hen), on by default.
        Box(Modifier.testTag("chat-page-show-push")) {
            SwitchRow(stringResource(R.string.chat_option_show_push), null, view.showPush) { option(ChatOption.SHOW_PUSH, it) }
        }
        RowDivider()
        // Floating chat (2026-12-04, hen): as Settings, or its opposite for this chat only.
        val settingsWords = stringResource(if (view.floatingInSettings) R.string.chat_option_floating_settings_on else R.string.chat_option_floating_settings_off)
        val ownWords = stringResource(if (view.floatingInSettings) R.string.chat_option_floating_off_here else R.string.chat_option_floating_on_here)
        PickRow(stringResource(R.string.chat_option_floating), if (view.floatingOwn) ownWords else settingsWords, "chat-page-floating") { close ->
            ChoiceRow(settingsWords, null, !view.floatingOwn) { option(ChatOption.FLOATING_OWN, false); close() }
            ChoiceRow(ownWords, null, view.floatingOwn) { option(ChatOption.FLOATING_OWN, true); close() }
        }
        RowDivider()
        // In the chat (2026-11-24, hen): push-to-talk voice and video kept as messages, and both live becoming a call.
        SwitchRow(stringResource(R.string.contact_keep_voice), stringResource(R.string.contact_keep_voice_body), chat in talk.keepVoice) { on ->
            set(ChatSwitches.with(talk, ChatSwitch.KEEP_VOICE, chat, on))
        }
        RowDivider()
        SwitchRow(stringResource(R.string.contact_keep_video), stringResource(R.string.contact_keep_video_body), chat in talk.keepVideo) { on ->
            set(ChatSwitches.with(talk, ChatSwitch.KEEP_VIDEO, chat, on))
        }
        RowDivider()
        SwitchRow(stringResource(R.string.contact_both_live_call), stringResource(R.string.contact_both_live_call_body), chat in talk.bothLiveCall) { on ->
            set(ChatSwitches.with(talk, ChatSwitch.BOTH_LIVE_CALL, chat, on))
        }
        RowDivider()
        ChatPushWordsRow(chat, talk, set)
        RowDivider()
        ChatSpeechLanguageRow(chat, talk, set)
        RowDivider()
        // Chat direction (2026-11-24, hen): follow the phone (the default), right to left, left to right. This phone only.
        val d = com.chencohen.ptt.messaging.ChatDirection
        val direction = talk.directionOf(chat)
        fun direct(to: Int) = set(talk.withDirection(chat, to))
        PickRow(
            stringResource(R.string.chat_direction),
            stringResource(
                when (direction) {
                    d.RTL -> R.string.chat_direction_rtl
                    d.LTR -> R.string.chat_direction_ltr
                    else -> R.string.chat_direction_follow
                },
            ),
            "chat-page-direction",
        ) { close ->
            ChoiceRow(stringResource(R.string.chat_direction_follow), stringResource(R.string.chat_direction_follow_body), direction == d.FOLLOW) { direct(d.FOLLOW); close() }
            ChoiceRow(stringResource(R.string.chat_direction_rtl), null, direction == d.RTL) { direct(d.RTL); close() }
            ChoiceRow(stringResource(R.string.chat_direction_ltr), null, direction == d.LTR) { direct(d.LTR); close() }
            androidx.compose.material3.Text(
                stringResource(R.string.chat_direction_body),
                color = com.chencohen.ptt.ui.style.LibraryColors.Muted,
                style = com.chencohen.ptt.ui.style.LibraryType.Caption,
                modifier = Modifier.padding(16.dp),
            )
        }
        RowDivider()
        // Chat colours (2026-11-27, hen): its own page, the card with its preview.
        val likeEveryone = talk.ownColorsOf(chat) == (-1 to -1) && talk.ownBrightOf(chat) == null
        InfoRow(
            stringResource(R.string.chat_colors),
            stringResource(if (likeEveryone) R.string.chat_colors_like_everyone else R.string.chat_colors_own),
            onClick = openColors,
        )
    }

    SectionTitle(stringResource(R.string.chat_page_media))
    SettingsCard {
        // Download videos at once (2026-11-28, hen; on by default since 2026-12-04, hen).
        SwitchRow(stringResource(R.string.media_videos_at_once), stringResource(R.string.media_videos_at_once_body), talk.videosAtOnceIn(chat)) { on ->
            set(ChatSwitches.with(talk, ChatSwitch.VIDEOS_LATER, chat, !on))
        }
        RowDivider()
        // Original videos (2026-11-28, hen): as Settings › Storage (the default), at once, or only when asked for.
        val own = talk.originalVideosFor[chat]
        fun choose(value: Boolean?) = set(talk.copy(originalVideosFor = if (value == null) talk.originalVideosFor - chat else talk.originalVideosFor + (chat to value)))
        PickRow(
            stringResource(R.string.media_original_videos_title),
            when (own) {
                null -> stringResource(R.string.media_original_videos_follow)
                true -> stringResource(R.string.media_original_videos_on)
                false -> stringResource(R.string.media_original_videos_off)
            },
            "chat-page-original-videos",
        ) { close ->
            ChoiceRow(
                stringResource(R.string.media_original_videos_follow),
                stringResource(if (talk.originalVideosAtOnce) R.string.media_original_videos_follow_on else R.string.media_original_videos_follow_off),
                own == null,
            ) { choose(null); close() }
            ChoiceRow(stringResource(R.string.media_original_videos_on), stringResource(R.string.media_original_videos_on_body), own == true) { choose(true); close() }
            ChoiceRow(stringResource(R.string.media_original_videos_off), stringResource(R.string.media_original_videos_off_body), own == false) { choose(false); close() }
        }
    }
    storage()
}

/**
 * A chat's own "My pushes as text" (2026-12-10, hen: "it should be enabled on the sender", on by default): as Settings ›
 * Talk (the default), On or Off for this chat only.
 */
@Composable
internal fun ChatPushWordsRow(chat: String, talk: TalkSettings, set: (TalkSettings) -> Unit) {
    val own = talk.pushWordsFor[chat]
    fun choose(on: Boolean?) = set(ChatSwitches.withPushWords(talk, chat, on))
    PickRow(
        stringResource(R.string.contact_push_words_title),
        stringResource(when (own) { null -> R.string.media_original_videos_follow; true -> R.string.contact_push_words_on; false -> R.string.contact_push_words_off }),
        "chat-page-push-words",
    ) { close ->
        ChoiceRow(
            stringResource(R.string.media_original_videos_follow),
            stringResource(if (talk.pushWords) R.string.contact_push_words_follow_on else R.string.contact_push_words_follow_off),
            own == null,
        ) { choose(null); close() }
        ChoiceRow(stringResource(R.string.contact_push_words_on), stringResource(R.string.contact_push_words_on_body), own == true) { choose(true); close() }
        ChoiceRow(stringResource(R.string.contact_push_words_off), stringResource(R.string.contact_push_words_off_body), own == false) { choose(false); close() }
    }
}

/** A chat's own Speech language (2026-12-01, hen): as Settings › Talk (the default), English or Hebrew. */
@Composable
private fun ChatSpeechLanguageRow(chat: String, talk: TalkSettings, set: (TalkSettings) -> Unit) {
    val phone = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val models = com.chencohen.ptt.ui.settings.rememberSpeechModels()
    val own = talk.speechLanguageFor[chat]
    val ownLanguage = SpeechLanguages.parse(own)
    fun choose(code: String?) = set(ChatSwitches.withSpeechLanguage(talk, chat, code))
    val now = SpeechLanguages.of(talk.speechLanguage, null, phone)
    PickRow(
        stringResource(R.string.contact_speech_language_title),
        if (ownLanguage == null) stringResource(R.string.media_original_videos_follow) else com.chencohen.ptt.ui.settings.speechLanguageName(ownLanguage),
        "chat-page-speech-language",
    ) { close ->
        Column(Modifier.testTag("speech-language-chat-follow")) {
            ChoiceRow(
                stringResource(R.string.media_original_videos_follow),
                com.chencohen.ptt.ui.settings.speechLanguageNow(now, models),
                ownLanguage == null,
                bodyTag = if (com.chencohen.ptt.ui.settings.speechModelMissing(now, models)) "speech-language-chat-follow-missing" else null,
            ) { choose(null); close() }
        }
        SpeechLanguage.entries.sortedBy { it != SpeechLanguage.ENGLISH }.forEach { language ->
            com.chencohen.ptt.ui.settings.SpeechLanguageRow(language, own, models, "speech-language-chat-${language.code}") { choose(language.code); close() }
        }
    }
}
