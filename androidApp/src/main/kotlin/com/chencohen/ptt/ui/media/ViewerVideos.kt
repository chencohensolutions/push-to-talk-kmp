package com.chencohen.ptt.ui.media

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * The viewer's video cache, as Journal's ServerVideos (2026-12-11, hen: "play the video the same way journal app is
 * playing"): a preview clip plays as it is read from the server, opened chunk by chunk ([StreamDataSource]), and the
 * parts played or buffered are kept in cache/viewer-videos, keyed by the clip's blob, so playing it again or seeking
 * back reads them here. Least recently used first, within [MAX_BYTES]. Nothing is read whole into memory.
 */
@OptIn(UnstableApi::class)
internal object ViewerVideos {
    private const val MAX_BYTES = 512L shl 20
    private var cache: SimpleCache? = null

    /** The process's one video cache (Media3 allows one per folder). */
    @Synchronized
    fun cache(context: Context): SimpleCache {
        cache?.let { return it }
        val app = context.applicationContext
        // The clips were written whole to cache/viewer-clips before: no longer read.
        File(app.cacheDir, "viewer-clips").takeIf { it.isDirectory }?.deleteRecursively()
        return SimpleCache(File(app.cacheDir, "viewer-videos"), LeastRecentlyUsedCacheEvictor(MAX_BYTES), StandaloneDatabaseProvider(app))
            .also { cache = it }
    }

    /** Reads through the cache, else from [open] (a stream from that byte on). */
    fun source(context: Context, open: (position: Long) -> com.chencohen.ptt.media.OriginalStream?): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache(context))
            .setUpstreamDataSourceFactory(StreamDataSource.Factory(open = open))
            // Unreadable cached parts are read again instead of failing the video.
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
}
