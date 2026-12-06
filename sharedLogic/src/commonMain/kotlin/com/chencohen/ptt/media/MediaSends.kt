package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.MediaKind
import com.chencohen.ptt.messaging.TextMessage

/**
 * What the sending notification says of my media messages on their way (2026-12-06, hen: "see the progress of encoding
 * and uploading, and also use notification so it will be processed in background, with stop button"): videos still
 * being made into clips first, then the upload. [done] is 0 to 1 within that step.
 */
data class MediaSend(
    /** The chat they go to (one of them, when they go to several). */
    val chat: String,
    val pictures: Int,
    val videos: Int,
    val step: Step,
    val done: Float,
) {
    enum class Step { ENCODING, UPLOADING }

    companion object {
        /**
         * The sends of [messages] (those in Messaging.mediaSends), from MediaSharing's [encoding] (by item) and
         * [uploads] (by message); null: none.
         */
        fun of(messages: List<TextMessage>, encoding: Map<String, Float>, uploads: Map<String, Float>): MediaSend? {
            val items = messages.flatMap { it.media?.items.orEmpty() }
            if (messages.isEmpty() || items.isEmpty()) return null
            val videos = items.count { it.kind == MediaKind.VIDEO }
            val making = items.mapNotNull { encoding[it.id] }
            val step = if (making.isNotEmpty()) Step.ENCODING else Step.UPLOADING
            val done = if (making.isNotEmpty()) making.average().toFloat()
            else messages.map { uploads[it.id] ?: 0f }.average().toFloat()
            return MediaSend(messages.first().user, items.size - videos, videos, step, done.coerceIn(0f, 1f))
        }
    }
}
