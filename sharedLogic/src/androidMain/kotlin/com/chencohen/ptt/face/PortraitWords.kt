package com.chencohen.ptt.face

import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * The prompt box's words in English for CLIP, which reads only English (2026-12-14, hen: "yes, add the prompt box"; the
 * app is Hebrew first): Hebrew goes through ML Kit's on-device translation (its model, about 30 MB, downloaded the
 * first time). The words as written when they have no Hebrew or can't be translated.
 */
object PortraitWords {
    private val HEBREW = Regex("[\\u0590-\\u05FF]")

    /** [text] with its Hebrew pieces (between commas) in English; the English ones as written. */
    suspend fun englishPieces(text: String): String {
        if (!HEBREW.containsMatchIn(text)) return text
        return text.split(',').map { piece -> if (HEBREW.containsMatchIn(piece)) " " + english(piece.trim()) else piece }.joinToString(",").trim()
    }

    suspend fun english(words: String): String {
        if (!HEBREW.containsMatchIn(words)) return words
        val translator = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.HEBREW).setTargetLanguage(TranslateLanguage.ENGLISH).build(),
        )
        return try {
            val ready = suspendCancellableCoroutine { c ->
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
                    .addOnSuccessListener { c.resume(true) }.addOnFailureListener { Log.w(TAG, "no Hebrew model", it); c.resume(false) }
            }
            if (!ready) return words
            suspendCancellableCoroutine { c ->
                translator.translate(words).addOnSuccessListener { c.resume(it) }
                    .addOnFailureListener { Log.w(TAG, "not translated", it); c.resume(words) }
            }.also { Log.i(TAG, "prompt in English: $it") }
        } finally {
            translator.close()
        }
    }

    private const val TAG = "Portrait"
}
