package com.linkstreamz.app

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.okhttp.OkHttpDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline replay for highlights.
 *
 * The first playback of a highlight runs through a Media3 `CacheDataSource`, so
 * every byte that is streamed is also written to [MediaCache] — the first play
 * therefore costs no extra data. When the player is closed, [topUp] fetches only
 * the spans that were not watched (a fully watched highlight fetches nothing),
 * so a later replay is served entirely from disk and works in airplane mode.
 *
 * Only direct files are cacheable. HLS/DASH highlights are excluded: making a
 * playlist offline requires every segment, which a single top-up cannot
 * guarantee, so those keep streaming normally instead of pretending otherwise.
 */
object HighlightOffline {
    private const val PREFS = "highlight_offline"
    private const val MARKED_PREFIX = "cached_"
    private const val URL_PREFIX = "url_"

    /** Long-lived scope for top-ups so closing the player cannot cancel them. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Ids with a top-up running, so re-entering a screen cannot start a second one. */
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    /** Stable identity for a highlight's offline copy (also used for logging). */
    fun offlineKey(highlightId: String): String = "highlight-$highlightId"

    /** True when [url] is a direct file that can be cached end-to-end. */
    fun canCacheOffline(url: String?): Boolean =
        url != null && DownloadSupport.canDownloadUrl(url)

    /**
     * The server whose URL is cached: a recommended direct server first, then any
     * direct server. Null when the highlight has no direct-file source.
     */
    fun sourceServer(highlight: Highlight): StreamServer? {
        val direct = highlight.servers.filter { canCacheOffline(it.url ?: it.videoUrl) }
        return direct.firstOrNull { it.recommended } ?: direct.firstOrNull()
    }

    fun sourceUrl(highlight: Highlight): String? =
        sourceServer(highlight)?.let { it.url ?: it.videoUrl }

    /**
     * True when this highlight is fully on disk for [url].
     *
     * The stored URL is part of the answer: if the feed hands out a new URL the
     * old cache entry no longer matches it and the highlight streams again.
     */
    fun isFullyCached(context: Context, highlightId: String, url: String?): Boolean {
        if (url == null) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(MARKED_PREFIX + highlightId, false) &&
            prefs.getString(URL_PREFIX + highlightId, null) == url
    }

    private fun markCached(context: Context, highlightId: String, url: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(MARKED_PREFIX + highlightId, true)
            .putString(URL_PREFIX + highlightId, url)
            .apply()
    }

    /**
     * Fetches the spans of [highlight] that are missing from the cache. Safe to
     * call repeatedly: it runs once per id at a time and skips completed items.
     */
    fun topUp(
        context: Context,
        highlight: Highlight,
        onFinished: (Boolean) -> Unit = {},
    ) {
        val server = sourceServer(highlight) ?: return
        val url = server.url ?: server.videoUrl ?: return
        if (isFullyCached(context, highlight.id, url)) return
        if (!inFlight.add(highlight.id)) return

        val appContext = context.applicationContext
        scope.launch {
            val ok = runCatching {
                val upstream: DataSource.Factory = DefaultDataSource.Factory(
                    appContext,
                    OkHttpDataSource.Factory(HttpClients.streamClient(direct = false))
                        .setDefaultRequestProperties(PlayerRequestHeaders.build(server.headers)),
                )
                val cache = MediaCache.get(appContext)
                // A downloading data source always writes to the cache, so the
                // writer only reads the spans that are still missing.
                val downloadDataSource = CacheDataSource.Factory()
                    .setCache(cache)
                    .setUpstreamDataSourceFactory(upstream)
                    .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(cache))
                    .createDataSourceForDownloading()
                try {
                    // The only public constructor takes a CacheDataSource plus an
                    // optional temp buffer and progress listener; nulls are fine.
                    CacheWriter(
                        downloadDataSource,
                        DataSpec(Uri.parse(DirectFileUrls.forPlayback(url))),
                        null as ByteArray?,
                        null as CacheWriter.ProgressListener?,
                    ).cache()
                } finally {
                    runCatching { downloadDataSource.close() }
                }
            }.isSuccess

            if (ok) markCached(appContext, highlight.id, url)
            inFlight.remove(highlight.id)
            onFinished(ok)
        }
    }
}