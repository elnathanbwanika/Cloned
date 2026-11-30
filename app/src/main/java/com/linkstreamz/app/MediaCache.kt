package com.linkstreamz.app

import android.content.Context
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * The app's single Media3 cache, used to replay highlights offline.
 *
 * Media3 requires exactly ONE [SimpleCache] instance per directory — opening the
 * same directory twice corrupts the index. Every caller therefore goes through
 * [get] and never constructs a SimpleCache itself.
 *
 * The cache lives in `cacheDir`, so the system may clear it under storage
 * pressure; playback falls back to the network when a span is missing.
 */
object MediaCache {
    /** Highlights are short clips; 400 MB holds many of them. */
    private const val CAP_BYTES: Long = 400L * 1024L * 1024L
    private const val DIR_NAME = "ls_media_cache"

    @Volatile
    private var instance: SimpleCache? = null

    fun get(context: Context): SimpleCache {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val dir = File(context.applicationContext.cacheDir, DIR_NAME)
            return SimpleCache(dir, LeastRecentlyUsedCacheEvictor(CAP_BYTES))
                .also { instance = it }
        }
    }

    /** Releases the cache and its index. Only used when the app data is reset. */
    fun release() {
        synchronized(this) {
            runCatching { instance?.release() }
            instance = null
        }
    }
}