package com.chencohen.ptt.media.live

/** How someone's delay is told: [LIVE] as good as now, [SLOW] their connection falls behind, [BACK] they went back in the film. */
enum class WatchPace { LIVE, SLOW, BACK, PAUSED }

val LiveViewer.pace: WatchPace get() = when {
    paused -> WatchPace.PAUSED
    behindMs < 4_950 -> WatchPace.LIVE
    behindMs < 59_500 -> WatchPace.SLOW
    else -> WatchPace.BACK
}

/**
 * Who watches, as small faces in one bar on the camera's screen (hen, 2026-12-28: "i want to see who connected with small face
 * and the delay"): in the order they came, as many as there is room for, and how many [Shown.more]. Who just came or left is
 * told by name for [NEWS_MS], also one there is no room for, in the last place.
 */
class WatchFaces {
    enum class News { NONE, CAME, LEFT }
    data class Face(val viewer: LiveViewer, val news: News)
    data class Shown(val faces: List<Face>, val more: Int)

    private class Seen(val viewer: LiveViewer, val cameAt: Long, val leftAt: Long?)

    private val seen = LinkedHashMap<String, Seen>()

    fun of(viewers: List<LiveViewer>, room: Int, now: Long): Shown {
        val here = viewers.associateBy { it.user }
        for ((user, was) in seen.toMap()) {
            if (user in here) continue
            val left = was.leftAt ?: now
            if (now - left >= NEWS_MS) seen.remove(user) else seen[user] = Seen(was.viewer, was.cameAt, left)
        }
        for (v in viewers) {
            val was = seen[v.user]
            seen[v.user] = Seen(v, if (was == null) now else was.cameAt, null)
        }
        val all = seen.values.map { Face(it.viewer, if (it.leftAt != null) News.LEFT else if (now - it.cameAt < NEWS_MS) News.CAME else News.NONE) }
        val shown = if (all.size <= room) all else {
            val news = all.drop(room).lastOrNull { it.news != News.NONE }
            if (news == null) all.take(room) else all.take(room - 1) + news
        }
        return Shown(shown, all.count { it.news != News.LEFT && it !in shown })
    }

    companion object {
        const val NEWS_MS = 3_000L
    }
}
