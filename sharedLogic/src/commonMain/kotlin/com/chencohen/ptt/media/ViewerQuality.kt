package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind

/**
 * What the viewer shows of a picture or video, for its quality chip (2026-12-06, hen: "its not clear if i am viewing
 * the preview or the original file, how to download the original file"; docs/screens/viewer.md): the preview and its
 * resolution, the original on its way, or the original.
 */
sealed interface ViewerQuality {
    /**
     * The preview, [label] its resolution ("1080p"); [offer]: the viewer shows "Get the original" for it, or, when the
     * original isn't on the server ([ask]; 2026-12-06), "Ask <name> for the original".
     */
    data class Preview(val label: String, val offer: Boolean, val ask: Boolean = false) : ViewerQuality

    /** The original is asked for and waits on its sharer's phone ([waitFor], [WaitFor] bits). */
    data class Asked(val waitFor: Int) : ViewerQuality

    /** The original is asked for or coming: [percent] of it here (null: not known yet). */
    data class Coming(val percent: Int?) : ViewerQuality

    /** The original, [label] its resolution ("4K"); [streamed]: played from the server, not kept here. */
    data class Original(val label: String, val streamed: Boolean) : ViewerQuality

    companion object {
        /**
         * [item]'s quality in the viewer, from where opening its original stands ([state]). Null for a file, and while
         * the original didn't come (the pill says why). [outgoing]: mine, never offered (its original opens at once);
         * [offerVideos]: a video's original comes only when asked (Get original videos at once is off).
         */
        fun of(item: AttachmentContent, state: OriginalState?, outgoing: Boolean, offerVideos: Boolean, onServer: Boolean = true): ViewerQuality? {
            if (item.kind != MediaKind.IMAGE && item.kind != MediaKind.VIDEO) return null
            return when (state) {
                is OriginalState.Ready -> Original(label(item.width, item.height), streamed = false)
                is OriginalState.Streaming -> Original(label(item.width, item.height), streamed = true)
                OriginalState.Asking -> Coming(null)
                is OriginalState.Waiting -> Asked(state.waitFor)
                is OriginalState.Coming -> Coming(if (state.total > 0) (state.done * 100 / state.total).toInt().coerceIn(0, 100) else null)
                null -> {
                    val shown = if (item.kind == MediaKind.VIDEO) item.clip ?: item.poster else item.previews.firstOrNull()
                    val video = item.kind == MediaKind.VIDEO && item.clip != null
                    Preview(shown?.let { label(it.width, it.height) }.orEmpty(), offer = video && !outgoing && offerVideos, ask = !outgoing && !onServer).let {
                        // A live film's original can be asked for once filming ended and it is whole.
                        if (item.live != null && item.sha256.isEmpty()) it.copy(offer = false, ask = false) else it
                    }
                }
                else -> null
            }
        }

        /**
         * A resolution in words, from its shorter side: 4K, 1440p, 1080p, 720p, 480p; else the pixel size; empty when
         * not known.
         */
        fun label(width: Int, height: Int): String {
            if (width <= 0 || height <= 0) return ""
            val short = minOf(width, height)
            return when {
                short >= 4320 -> "8K"
                short >= 2160 -> "4K"
                short >= 1440 -> "1440p"
                short >= 1080 -> "1080p"
                short >= 720 -> "720p"
                short >= 480 -> "480p"
                else -> "$width × $height"
            }
        }
    }
}
