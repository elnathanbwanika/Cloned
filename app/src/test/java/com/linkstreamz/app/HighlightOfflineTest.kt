package com.linkstreamz.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightOfflineTest {
    private fun highlight(
        id: String = "h1",
        servers: List<StreamServer> = emptyList(),
    ) = Highlight(
        id = id,
        eventId = null,
        title = "Highlight $id",
        duration = "2:00",
        dateMs = null,
        thumb = null,
        home = null,
        away = null,
        servers = servers,
    )

    @Test
    fun offlineKeyIsStableAndPrefixed() {
        assertEquals("highlight-42", HighlightOffline.offlineKey("42"))
        assertEquals(HighlightOffline.offlineKey("42"), HighlightOffline.offlineKey("42"))
    }

    @Test
    fun offlineKeyNeverCollidesWithOtherIdSpaces() {
        val key = HighlightOffline.offlineKey("12")
        assertTrue(key != "12")
        assertTrue(key != DownloadManager.highlightKey("12"))
        assertEquals("hl-12", DownloadManager.highlightKey("12"))
    }

    @Test
    fun directFilesCanBeCachedOffline() {
        assertTrue(HighlightOffline.canCacheOffline("https://cdn.example.com/hl.mp4"))
        assertTrue(HighlightOffline.canCacheOffline("https://cdn.example.com/hl.mkv?token=1"))
    }

    @Test
    fun playlistsAndBlankUrlsCannotBeCachedOffline() {
        assertFalse(HighlightOffline.canCacheOffline("https://cdn.example.com/master.m3u8"))
        assertFalse(HighlightOffline.canCacheOffline("https://cdn.example.com/manifest.mpd"))
        assertFalse(HighlightOffline.canCacheOffline(""))
        assertFalse(HighlightOffline.canCacheOffline(null))
    }

    @Test
    fun recommendedDirectServerWins() {
        val servers = listOf(
            StreamServer("first", url = "https://cdn.example.com/first.mp4"),
            StreamServer("best", url = "https://cdn.example.com/best.mp4", recommended = true),
        )
        assertEquals(
            "https://cdn.example.com/best.mp4",
            HighlightOffline.sourceUrl(highlight(servers = servers)),
        )
    }

    @Test
    fun fallsBackToAnyDirectServerWhenNoneIsRecommended() {
        val servers = listOf(
            StreamServer("hls", url = "https://cdn.example.com/master.m3u8", recommended = true),
            StreamServer("file", url = "https://cdn.example.com/file.mkv"),
        )
        assertEquals(
            "https://cdn.example.com/file.mkv",
            HighlightOffline.sourceUrl(highlight(servers = servers)),
        )
    }

    @Test
    fun hlsOnlyHighlightHasNoOfflineSource() {
        val hlsOnly = listOf(
            StreamServer("hls", url = "https://cdn.example.com/master.m3u8", recommended = true),
        )
        assertNull(HighlightOffline.sourceUrl(highlight(servers = hlsOnly)))
        assertNull(HighlightOffline.sourceServer(highlight(servers = hlsOnly)))
        assertNull(HighlightOffline.sourceUrl(highlight(servers = emptyList())))
    }
}