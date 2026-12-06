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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chencohen.ptt.R
import com.chencohen.ptt.messaging.TalkSettings
import com.chencohen.ptt.speech.PushSpeech
import com.chencohen.ptt.talk.SpeechLanguage
import com.chencohen.ptt.talk.SpeechLanguages
import com.chencohen.ptt.ui.style.LibraryColors
import com.chencohen.ptt.ui.style.LibraryType
import com.chencohen.ptt.ui.style.RowDivider
import com.chencohen.ptt.ui.style.SecondaryButton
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

/** Each language's model as this phone has it (PushSpeech), read again when the page comes up; null: no speech here. */
@Composable
internal fun rememberSpeechModels(): Map<SpeechLanguage, PushSpeech.LanguageModel>? {
    val speech = (androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.chencohen.ptt.TalkApp)?.pushSpeech
    androidx.lifecycle.compose.LifecycleResumeEffect(speech) {
        speech?.refresh()
        onPauseOrDispose {}
    }
    return speech?.state?.collectAsStateWithLifecycle()?.value?.models
}

/** Whether [language]'s model is not on this phone (without speech state nothing is told). */
internal fun speechModelMissing(language: SpeechLanguage, models: Map<SpeechLanguage, PushSpeech.LanguageModel>?): Boolean =
    models != null && models[language]?.status != PushSpeech.ModelStatus.Downloaded

/** "Now: English", and when its model isn't here: that there are no words until it comes (it downloads on Wi-Fi). */
@Composable
internal fun speechLanguageNow(language: SpeechLanguage, models: Map<SpeechLanguage, PushSpeech.LanguageModel>?): String =
    stringResource(
        if (speechModelMissing(language, models)) R.string.speech_language_now_missing else R.string.speech_language_now,
        speechLanguageName(language),
    )

/**
 * One language of a Speech language picker (2026-12-01, hen: "it should be greyed with explanation"): greyed and not
 * selectable while its model isn't on this phone (SpeechLanguages.selectable), with what to do under it; one already
 * [chosen] stays shown as chosen, with the same words if its model is gone. [tag] marks the row, `<tag>-needs` the words.
 */
@Composable
internal fun SpeechLanguageRow(
    language: SpeechLanguage,
    chosen: String?,
    models: Map<SpeechLanguage, PushSpeech.LanguageModel>?,
    tag: String,
    choose: () -> Unit,
) {
    val onPhone = if (models == null) SpeechLanguage.entries.toSet() else models.filterValues { it.status == PushSpeech.ModelStatus.Downloaded }.keys
    val enabled = SpeechLanguages.selectable(language, chosen, onPhone)
    val missing = language !in onPhone
    val note = if (missing) {
        val status = models?.get(language)?.status
        when {
            status == PushSpeech.ModelStatus.Unavailable -> stringResource(R.string.speech_model_unavailable)
            status is PushSpeech.ModelStatus.Downloading -> stringResource(R.string.speech_language_needs_downloading, speechLanguageName(language))
            else -> stringResource(R.string.speech_language_needs, speechLanguageName(language), megabytes(models?.get(language)?.size ?: 0))
        }
    } else {
        null
    }
    Column(Modifier.testTag(tag)) {
        ChoiceRow(speechLanguageName(language), note, chosen == language.code, enabled = enabled, bodyTag = if (note != null) "$tag-needs" else null) { choose() }
    }
}

/**
 * Settings › Talk › Voice as text › Speech language (2026-12-01, hen: "default as system language and allowed to
 * change in global settings"), as one row since 2026-12-06 (the settings reorganization): the phone's language (the
 * default), English or Hebrew; a language whose model isn't here is greyed with what to do.
 */
@Composable
internal fun SpeechLanguagePickRow(settings: TalkSettings, models: Map<SpeechLanguage, PushSpeech.LanguageModel>?, change: (TalkSettings) -> Unit) {
    val phone = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val now = SpeechLanguages.forPhone(phone)
    val chosen = SpeechLanguages.parse(settings.speechLanguage)
    val value = if (chosen == null) {
        stringResource(R.string.speech_language_phone_value, speechLanguageName(now))
    } else {
        speechLanguageName(chosen)
    }
    PickRow(stringResource(R.string.speech_language_title), value, "speech-language") { close ->
        Column(Modifier.testTag("speech-language-phone")) {
            ChoiceRow(
                stringResource(R.string.speech_language_phone),
                speechLanguageNow(now, models),
                settings.speechLanguage == SpeechLanguages.PHONE,
                bodyTag = if (speechModelMissing(now, models)) "speech-language-phone-missing" else null,
            ) {
                change(settings.copy(speechLanguage = SpeechLanguages.PHONE))
                close()
            }
        }
        SpeechLanguage.entries.sortedBy { it != SpeechLanguage.ENGLISH }.forEach { language ->
            RowDivider()
            SpeechLanguageRow(language, settings.speechLanguage, models, "speech-language-${language.code}") {
                change(settings.copy(speechLanguage = language.code))
                close()
            }
        }
    }
}

/** Settings › Talk › Voice as text › Speech models: which are on this phone, and each with its own Download. */
@Composable
internal fun SpeechModelsRow(models: Map<SpeechLanguage, PushSpeech.LanguageModel>, download: (SpeechLanguage) -> Unit) {
    val ordered = SpeechLanguage.entries.sortedBy { it != SpeechLanguage.ENGLISH }
    val here = ordered.filter { models[it]?.status == PushSpeech.ModelStatus.Downloaded }.map { speechLanguageName(it) }
    val value = if (here.isEmpty()) stringResource(R.string.speech_models_none) else stringResource(R.string.speech_models_here, here.joinToString(", "))
    PickRow(stringResource(R.string.speech_models_title), value, "speech-models") {
        // Every language's, so one that isn't here yet can be downloaded before it is chosen.
        ordered.forEachIndexed { i, language ->
            if (i > 0) RowDivider()
            models[language]?.let { SpeechModelRow(language, it) { download(language) } }
        }
    }
}

/**
 * Settings › Advanced › Speech engine, on a Snapdragon 8 Elite only (2026-12-01, hen: "add litert on npu too, i want
 * to compare them both, add in advanced settings a way to switch between them"): the NPU engine, each with the numbers
 * of the last voice bubble it wrote out.
 */
@Composable
internal fun SpeechEngineRow(state: PushSpeech.State, choose: (PushSpeech.Engine) -> Unit) {
    val engines = listOf(
        PushSpeech.Engine.QNN to R.string.speech_engine_qnn,
        PushSpeech.Engine.LITERT_NPU to R.string.speech_engine_litert,
    )
    val fellBack = state.models.values.any { it.using == PushSpeech.Engine.CPU }
    val value = engines.firstOrNull { it.first == state.chosen }?.let { stringResource(it.second) }
    PickRow(stringResource(R.string.speech_engine_title), if (fellBack) stringResource(R.string.speech_engine_fell_back) else value, "speech-engine") { close ->
        engines.forEachIndexed { i, (engine, title) ->
            if (i > 0) RowDivider()
            Column(Modifier.testTag("speech-engine-${engine.key}")) {
                ChoiceRow(stringResource(title), lastRun(state.runs[engine]), state.chosen == engine) {
                    choose(engine)
                    close()
                }
            }
        }
        Text(stringResource(R.string.speech_engine_note), color = LibraryColors.Muted, style = LibraryType.Caption, modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun lastRun(run: PushSpeech.Run?): String = if (run == null) {
    stringResource(R.string.speech_run_none)
} else {
    stringResource(R.string.speech_run, run.audioMs / 1000f, run.runMs / 1000f, run.loadMs / 1000f, run.memoryMb.toInt())
}
