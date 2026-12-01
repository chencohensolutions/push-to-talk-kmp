package com.chencohen.ptt.talk

/**
 * A language voice bubbles are written out in (2026-12-01, hen: "the model language should be selected per chat, default
 * as system language and allowed to change in global settings"): each has its own speech model (Android: PushSpeech).
 */
enum class SpeechLanguage(val code: String) {
    HEBREW("he"),
    ENGLISH("en"),
}

/** Which language a chat's voice is written out in: Settings › Talk's choice, a chat's own over it, the phone's language. */
object SpeechLanguages {
    /** Settings' default, and a chat's "As in Settings" is no choice at all: the phone's own language. */
    const val PHONE = "phone"

    /** The choices Settings › Talk offers, in order: [PHONE], then a language's [SpeechLanguage.code]. */
    val choices: List<String> = listOf(PHONE) + SpeechLanguage.entries.map { it.code }

    fun parse(choice: String?): SpeechLanguage? = SpeechLanguage.entries.firstOrNull { it.code == choice }

    /**
     * The language of a phone set to [phoneLanguage] (a code such as "he", "iw", "en", "de"): Hebrew for Hebrew, English
     * for everything else (those are the models there are).
     */
    fun forPhone(phoneLanguage: String): SpeechLanguage =
        if (phoneLanguage.lowercase().let { it == "he" || it == "iw" }) SpeechLanguage.HEBREW else SpeechLanguage.ENGLISH

    /** The language for a chat: its own choice ([chatChoice], null: As in Settings), else [global], and [PHONE] means the phone's. */
    fun of(global: String, chatChoice: String?, phoneLanguage: String): SpeechLanguage =
        parse(chatChoice) ?: parse(global) ?: forPhone(phoneLanguage)
}
