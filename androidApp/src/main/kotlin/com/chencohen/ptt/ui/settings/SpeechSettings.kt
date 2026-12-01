package com.chencohen.ptt.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.speech.PushSpeech
import com.chencohen.ptt.talk.SpeechLanguage
import com.chencohen.ptt.talk.SpeechLanguages
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.PageNote
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SecondaryButton
import com.chencohen.ptt.ui.style.SectionTitle
import com.chencohen.ptt.ui.style.SettingsCard
import com.chencohen.ptt.ui.talk.ChoiceRow

/** A size in whole megabytes (of a million bytes). */
private fun megabytes(bytes: Long) = ((bytes + 500_000) / 1_000_000).toInt()

/**
 * Settings › Talk › Speech model (2026-12-01, hen: "download the model from settings if the model not exists"), under
 * Write out voice bubbles: where the model this phone uses stands, and Download (on any network) while it isn't
 * here.
 */
@Composable
internal fun SpeechModelRow(language: SpeechLanguage, state: PushSpeech.LanguageModel, download: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("speech-model-${language.code}")) {
        Text(stringResource(R.string.speech_model_for, speechLanguageName(language)), color = LibraryColors.OnBackground, style = LibraryType.RowTitle)
        val status = state.status
        val size = megabytes(state.size)
        val words = when (status) {
            PushSpeech.ModelStatus.Downloaded -> stringResource(R.string.speech_model_here, size)
            is PushSpeech.ModelStatus.Downloading -> stringResource(R.string.speech_model_downloading, megabytes(status.done), size)
            PushSpeech.ModelStatus.Failed -> stringResource(R.string.speech_model_failed, size)
            PushSpeech.ModelStatus.NotDownloaded -> stringResource(R.string.speech_model_missing, size)
            PushSpeech.ModelStatus.Unavailable -> stringResource(R.string.speech_model_unavailable)
        }
        Text(
            words,
            color = if (status == PushSpeech.ModelStatus.Failed) LibraryColors.Warning else LibraryColors.Muted,
            style = LibraryType.Caption,
        )
        if (status is PushSpeech.ModelStatus.Downloading) {
            LinearProgressIndicator(progress = { (status.done.toFloat() / state.size).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = LibraryColors.Accent)
        }
        if (status == PushSpeech.ModelStatus.NotDownloaded || status == PushSpeech.ModelStatus.Failed) {
            SecondaryButton(
                stringResource(if (status == PushSpeech.ModelStatus.Failed) R.string.speech_model_retry else R.string.speech_model_download),
                download,
                Modifier.padding(top = 8.dp).testTag("speech-download-${language.code}"),
            )
        }
    }
}

/** A language's name in the app's language. */
@Composable
internal fun speechLanguageName(language: SpeechLanguage): String =
    stringResource(if (language == SpeechLanguage.ENGLISH) R.string.speech_language_en else R.string.speech_language_he)

/**
 * Settings › Talk › Speech language (2026-12-01, hen: "default as system language and allowed to change in global
 * settings"): the phone's language (the default), English or Hebrew, and each language's model with its own Download.
 */
@Composable
internal fun SpeechLanguageSection(settings: TalkSettings, models: Map<SpeechLanguage, PushSpeech.LanguageModel>?, change: (TalkSettings) -> Unit, download: (SpeechLanguage) -> Unit) {
    val phone = java.util.Locale.getDefault().language
    SectionTitle(stringResource(R.string.speech_language_title))
    SettingsCard {
        Column(Modifier.testTag("speech-language-phone")) {
            ChoiceRow(
                stringResource(R.string.speech_language_phone),
                stringResource(R.string.speech_language_now, speechLanguageName(SpeechLanguages.forPhone(phone))),
                settings.speechLanguage == SpeechLanguages.PHONE,
            ) { change(settings.copy(speechLanguage = SpeechLanguages.PHONE)) }
        }
        SpeechLanguage.entries.sortedBy { it != SpeechLanguage.ENGLISH }.forEach { language ->
            RowDivider()
            Column(Modifier.testTag("speech-language-${language.code}")) {
                ChoiceRow(speechLanguageName(language), null, settings.speechLanguage == language.code) { change(settings.copy(speechLanguage = language.code)) }
            }
        }
    }
    PageNote(stringResource(R.string.speech_language_note))
    if (models != null) {
        SectionTitle(stringResource(R.string.speech_models_title))
        SettingsCard {
            // The models this phone uses: Settings' language, and any a chat chose.
            val inUse = settings.speechLanguagesInUse(phone)
            SpeechLanguage.entries.sortedBy { it != SpeechLanguage.ENGLISH }.filter { it in inUse || models[it]?.status == PushSpeech.ModelStatus.Downloaded }.forEachIndexed { i, language ->
                if (i > 0) RowDivider()
                models[language]?.let { SpeechModelRow(language, it) { download(language) } }
            }
        }
    }
}

/**
 * Settings › Talk › Advanced, on a Snapdragon 8 Elite only (2026-12-01, hen: "add litert on npu too, i want to compare
 * them both, add in advanced settings a way to switch between them"): the NPU engine, each with the numbers of the
 * last voice bubble it wrote out.
 */
@Composable
internal fun SpeechEngineSection(state: PushSpeech.State, choose: (PushSpeech.Engine) -> Unit) {
    SectionTitle(stringResource(R.string.speech_advanced_title))
    SettingsCard {
        listOf(
            PushSpeech.Engine.QNN to R.string.speech_engine_qnn,
            PushSpeech.Engine.LITERT_NPU to R.string.speech_engine_litert,
        ).forEachIndexed { i, (engine, title) ->
            if (i > 0) RowDivider()
            Column(Modifier.testTag("speech-engine-${engine.key}")) {
                ChoiceRow(stringResource(title), lastRun(state.runs[engine]), state.chosen == engine) { choose(engine) }
            }
        }
    }
    // The chosen engine didn't load: the CPU's runs meanwhile.
    if (state.models.values.any { it.using == PushSpeech.Engine.CPU }) PageNote(stringResource(R.string.speech_engine_fell_back))
    PageNote(stringResource(R.string.speech_engine_note))
}

@Composable
private fun lastRun(run: PushSpeech.Run?): String = if (run == null) {
    stringResource(R.string.speech_run_none)
} else {
    stringResource(R.string.speech_run, run.audioMs / 1000f, run.runMs / 1000f, run.loadMs / 1000f, run.memoryMb.toInt())
}
