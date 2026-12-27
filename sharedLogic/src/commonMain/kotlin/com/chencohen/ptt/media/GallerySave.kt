package com.chencohen.ptt.media

import com.chencohen.ptt.messaging.AttachmentContent
import com.chencohen.ptt.messaging.MediaKind

/**
 * The viewer's Save to Gallery (2026-12-24, hen: "add a button save to gallery near the share button"): when it is
 * offered, what it saves, and whether the picture or video counts as saved.
 */
object GallerySave {
    /** What of an item is in the phone's Gallery by this button. */
    enum class Saved { NO, PREVIEW, ORIGINAL }

    /** Where the bytes to save come from: the original kept here, the original read from the server, or the preview. */
    enum class From { ORIGINAL, STREAM, PREVIEW }

    /** What saving [item] takes now, the best there is; null: nothing can be saved yet (a film still filmed). */
    fun from(item: AttachmentContent, state: OriginalState?): From? = when {
        item.kind != MediaKind.IMAGE && item.kind != MediaKind.VIDEO -> null
        state is OriginalState.Ready -> From.ORIGINAL
        state is OriginalState.Streaming -> From.STREAM
        item.kind == MediaKind.IMAGE && item.previews.isNotEmpty() -> From.PREVIEW
        item.kind == MediaKind.VIDEO && item.clip?.growing == false -> From.PREVIEW
        else -> null
    }

    /**
     * Whether the button shows on [item]. My own ([mine]) that came from the Gallery is there already; until this phone
     * knows where mine is, it isn't offered.
     */
    fun offered(item: AttachmentContent, state: OriginalState?, mine: Boolean): Boolean = when {
        mine && (state == null || state is OriginalState.Ready && state.local && inGallery(state.path)) -> false
        else -> from(item, state) != null
    }

    /** Whether it counts as saved: a saved preview doesn't once the original can be saved in its place. */
    fun isSaved(saved: Saved, item: AttachmentContent, state: OriginalState?): Boolean = when (saved) {
        Saved.NO -> false
        Saved.ORIGINAL -> true
        Saved.PREVIEW -> from(item, state).let { it == null || it == From.PREVIEW }
    }

    /** Whether [path], where my own was shared from, is an entry of the Gallery (the phone's media store or Samsung's). */
    fun inGallery(path: String): Boolean {
        if (!path.startsWith("content://")) return false
        val authority = path.removePrefix("content://").substringBefore('/').substringAfterLast('@')
        return authority == "media" || authority == "com.android.providers.media.documents" || authority.startsWith("com.sec.android.gallery3d")
    }
}
