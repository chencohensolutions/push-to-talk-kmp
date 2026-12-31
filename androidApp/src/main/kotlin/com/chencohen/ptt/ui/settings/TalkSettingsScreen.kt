package com.chencohen.ptt.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import com.chencohen.ptt.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.talk.CatchUpMode
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.style.SettingsScaffold
import com.chencohen.ptt.ui.talk.ChoiceRow
import com.chencohen.ptt.ui.talk.SwitchRow

/**
 * Settings › Talk (docs/screens/settings.md), grouped by the moment since 2026-12-06 (hen: the settings
 * reorganization): When someone talks to me, When I talk, When I write, and Voice as text. A list of choices is one row showing the
 * chosen one. How Talk gets attention (the floating windows, the lock screen) is on Notifications and sounds.
 */
@Composable
internal fun TalkSettingsScreen(
    settings: TalkSettings,
    /** The conversations a button can talk in: chat key and name. */
    chats: List<Pair<String, String>>,
    back: () -> Unit,
    change: (TalkSettings) -> Unit,
) {
    // The speech model and its engine (PushSpeech), read again each time the page comes up.
    val speech = (androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.chencohen.ptt.TalkApp)?.pushSpeech
    val speechState = speech?.state?.let { flow ->
        flow.collectAsStateWithLifecycle().value
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(speech) {
        speech?.refresh()
        onPauseOrDispose {}
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    SettingsScaffold(stringResource(R.string.settings_talk_title), back) {
        SectionTitle(stringResource(R.string.talk_section_hear))
        SettingsCard {
            val modes = listOf(
                CatchUpMode.SHORTEN_PAUSES_AND_SPEED_UP to (R.string.talk_catch_up_both to R.string.talk_catch_up_both_body),
                CatchUpMode.SHORTEN_PAUSES to (R.string.talk_catch_up_pauses to R.string.talk_catch_up_pauses_body),
                CatchUpMode.OFF to (R.string.talk_catch_up_off to R.string.talk_catch_up_off_body),
            )
            val chosen = modes.firstOrNull { it.first == settings.catchUp } ?: modes[1]
            PickRow(stringResource(R.string.talk_catch_up_title), stringResource(chosen.second.first), "talk-catch-up") { close ->
                modes.forEachIndexed { i, (mode, words) ->
                    if (i > 0) RowDivider()
                    ChoiceRow(stringResource(words.first), stringResource(words.second), settings.catchUp == mode) {
                        change(settings.copy(catchUp = mode))
                        close()
                    }
                }
            }
            RowDivider()
            // Play voice on (2026-12-08, hen): the call volume on the speaker by default ("make the call volume as
            // default"), the assistant's volume (Samsung's "Digital assistant" slider), or media's as before.
            val outputs = listOf(
                com.chencohen.ptt.talk.TalkOutput.CALL to (R.string.talk_output_call to R.string.talk_output_call_body),
                com.chencohen.ptt.talk.TalkOutput.ASSISTANT to (R.string.talk_output_assistant to R.string.talk_output_assistant_body),
                com.chencohen.ptt.talk.TalkOutput.MEDIA to (R.string.talk_output_media to R.string.talk_output_media_body),
            )
            val output = outputs.first { it.first == settings.talkOutput }
            PickRow(stringResource(R.string.talk_output_title), stringResource(output.second.first), "talk-output") { close ->
                outputs.forEachIndexed { i, (choice, words) ->
                    if (i > 0) RowDivider()
                    ChoiceRow(stringResource(words.first), stringResource(words.second), settings.talkOutput == choice) {
                        change(settings.copy(talkOutput = choice))
                        close()
                    }
                }
            }
            RowDivider()
            // Talk volume (2026-11-25, hen: "turn up the volume when incoming voice"): on, the media volume is set to the
            // level below while someone talks; the volume keys meanwhile set it too. Only on the media volume: the
            // assistant's can't be set by an app, and the call volume is set with the keys while it plays.
            if (settings.talkOutput == com.chencohen.ptt.talk.TalkOutput.MEDIA) {
                SwitchRow(stringResource(R.string.talk_volume), stringResource(R.string.talk_volume_body), settings.unmuteForTalk) {
                    change(settings.copy(unmuteForTalk = it))
                }
                if (settings.unmuteForTalk) TalkVolumeSlider(settings.talkVolume) { change(settings.copy(talkVolume = it)) }
                RowDivider()
            }
            // Urgent pushes at full volume (2026-12-13, hen: "urgent is playing at full volume by default and that i can
            // tweak it"): the volume talk plays on goes up to this level for an urgent push.
            SwitchRow(stringResource(R.string.talk_urgent_volume), stringResource(R.string.talk_urgent_volume_body), settings.urgentFullVolume) {
                change(settings.copy(urgentFullVolume = it))
            }
            if (settings.urgentFullVolume) UrgentVolumeSlider(settings.urgentVolume) { change(settings.copy(urgentVolume = it)) }
            RowDivider()
            // Contacts see my Talk volume (2026-12-13, hen): told to a contact as they enter our chat, in its header.
            SwitchRow(stringResource(R.string.talk_share_volume), stringResource(R.string.talk_share_volume_body), settings.shareTalkVolume) {
                change(settings.copy(shareTalkVolume = it))
            }
            RowDivider()
            // Contacts see where Talk plays (2026-12-31, hen): told with it.
            SwitchRow(stringResource(R.string.talk_share_output), stringResource(R.string.talk_share_output_body), settings.shareTalkOutput) {
                change(settings.copy(shareTalkOutput = it))
            }
            RowDivider()
            SwitchRow(stringResource(R.string.talk_boost), stringResource(R.string.talk_boost_body), settings.boostVoice) {
                change(settings.copy(boostVoice = it))
            }
            RowDivider()
            // On by default (2026-11-25, hen): music and videos in other apps go quieter while someone talks.
            SwitchRow(stringResource(R.string.talk_lower_others), stringResource(R.string.talk_lower_others_body), settings.lowerOthersForTalk) {
                change(settings.copy(lowerOthersForTalk = it))
            }
            RowDivider()
            // Follow face on push-to-video (2026-11-23, hen: "optional, off by default"); calls keep their own.
            val followPrefs = androidx.compose.runtime.remember { context.getSharedPreferences("call_view", android.content.Context.MODE_PRIVATE) }
            var followTalk by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(followPrefs.getBoolean(com.chencohen.ptt.ui.talk.FOLLOW_TALK, false)) }
            SwitchRow(stringResource(R.string.talk_follow_face), stringResource(R.string.talk_follow_face_body), followTalk) { on ->
                followTalk = on
                followPrefs.edit().putBoolean(com.chencohen.ptt.ui.talk.FOLLOW_TALK, on).apply()
            }
        }
        SectionTitle(stringResource(R.string.talk_section_talk))
        SettingsCard {
            // Off by default (2026-12-06, hen): LiveKit's prewarm opens the recorder while a Push button shows, so a press is live at once.
            SwitchRow(stringResource(R.string.talk_keep_mic), stringResource(R.string.talk_keep_mic_body), settings.keepMicReady) {
                change(settings.copy(keepMicReady = it))
            }
            RowDivider()
            SwitchRow(stringResource(R.string.talk_buttons), stringResource(R.string.talk_buttons_body), settings.hardwareButtons) {
                change(settings.copy(hardwareButtons = it))
            }
            RowDivider()
            val chat = chats.firstOrNull { it.first == settings.defaultChat }
            PickRow(stringResource(R.string.talk_default_title), chat?.second ?: stringResource(R.string.talk_default_none), "talk-default-chat") { close ->
                ChoiceRow(stringResource(R.string.talk_default_none), null, settings.defaultChat == null) {
                    change(settings.copy(defaultChat = null))
                    close()
                }
                chats.forEach { (key, name) ->
                    RowDivider()
                    ChoiceRow(name, null, settings.defaultChat == key) {
                        change(settings.copy(defaultChat = key))
                        close()
                    }
                }
            }
            RowDivider()
            SwitchRow(stringResource(R.string.talk_stay_connected), stringResource(R.string.talk_stay_connected_note), settings.stayConnected) {
                change(settings.copy(stayConnected = it))
            }
        }
        SectionTitle(stringResource(R.string.talk_section_write))
        SettingsCard {
            // Which of the two the keyboard's Enter is, Send or a new line; the text box's button is the other (2026-12-26, hen).
            SwitchRow(stringResource(R.string.talk_enter_sends), stringResource(if (settings.enterSends) R.string.talk_enter_sends_on else R.string.talk_enter_sends_off), settings.enterSends) {
                change(settings.copy(enterSends = it))
            }
        }
        // How pictures and videos look in this phone's chats (2026-12-31, hen; ChatShape): a sender's own choice or crop wins.
        SectionTitle(stringResource(R.string.talk_section_chat))
        SettingsCard {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.testTag("talk-squares")) {
                SwitchRow(stringResource(R.string.talk_squares), stringResource(R.string.talk_squares_body), settings.squares) {
                    change(settings.copy(squares = it))
                }
            }
        }
        com.chencohen.ptt.ui.talk.SaverSettings(settings, change)
        SectionTitle(stringResource(R.string.talk_section_text))
        SettingsCard {
            // My pushes sent as words (2026-12-10, hen: "it should be enabled on the sender", "and it on by default"):
            // what I say while I hold Push is written out here and sent as I say it, like live typing.
            SwitchRow(stringResource(R.string.talk_push_words), stringResource(R.string.talk_push_words_body), settings.pushWords) {
                change(settings.copy(pushWords = it))
            }
            RowDivider()
            // Voice bubbles as text (2026-11-30, hen; on by default): each phone writes out its own; nothing is sent.
            // Since 2026-12-10 a fallback for pushes that came without words (hen: "the local transcribing of incoming
            // voice is as fallback and could be disabled").
            SwitchRow(stringResource(R.string.talk_write_out), stringResource(R.string.talk_write_out_body), settings.writeOutPushes) {
                change(settings.copy(writeOutPushes = it))
            }
            if (settings.writeOutPushes) {
                RowDivider()
                SpeechLanguagePickRow(settings, speechState?.models) { new ->
                    change(new)
                    // A language chosen: its model comes by itself on Wi-Fi.
                    speech?.prepare(new.speechLanguagesInUse(java.util.Locale.getDefault().language))
                }
                val models = speechState?.models
                if (models != null) {
                    RowDivider()
                    SpeechModelsRow(models) { speech?.download(it) }
                }
            }
        }
        if (settings.writeOutPushes) PageNote(stringResource(R.string.speech_language_note))
    }
}

/** Settings › Talk › Talk volume's level, 10% to 100% of the media volume; kept when the finger lifts. */
/** Urgent pushes at full volume's level, 30% to 100% (TalkLoudness.MIN_URGENT_SHARE). */
@Composable
private fun UrgentVolumeSlider(share: Double, set: (Double) -> Unit) {
    var value by androidx.compose.runtime.remember(share) { androidx.compose.runtime.mutableFloatStateOf(share.toFloat()) }
    val label = stringResource(R.string.talk_urgent_volume_level, kotlin.math.round(value * 100).toInt())
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        androidx.compose.material3.Text(label, color = com.chencohen.ptt.ui.style.LibraryColors.Muted, style = com.chencohen.ptt.ui.style.LibraryType.Caption)
        androidx.compose.material3.Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { set(value.toDouble()) },
            valueRange = com.chencohen.ptt.talk.TalkLoudness.MIN_URGENT_SHARE.toFloat()..1f,
            modifier = androidx.compose.ui.Modifier.testTag("talk-urgent-volume-level").semantics { contentDescription = label },
        )
    }
}

@Composable
private fun TalkVolumeSlider(share: Double, set: (Double) -> Unit) {
    var value by androidx.compose.runtime.remember(share) { androidx.compose.runtime.mutableFloatStateOf(share.toFloat()) }
    val label = stringResource(R.string.talk_volume_level, kotlin.math.round(value * 100).toInt())
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        androidx.compose.material3.Text(label, color = com.chencohen.ptt.ui.style.LibraryColors.Muted, style = com.chencohen.ptt.ui.style.LibraryType.Caption)
        androidx.compose.material3.Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { set(value.toDouble()) },
            valueRange = 0.1f..1f,
            modifier = androidx.compose.ui.Modifier.semantics { contentDescription = label },
        )
    }
}
