package com.linkstreamz.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PointsRulesTest {
    @Test fun configuredPricesMatchProductRules() {
        assertEquals(10, PointsRules.MOVIE_DOWNLOAD)
        assertEquals(10, PointsRules.downloadCost("movie"))
        assertEquals(2, PointsRules.downloadCost(DownloadManager.KIND_HIGHLIGHT))
        assertEquals(0, PointsRules.downloadCost("episode"))
        assertEquals(8, PointsRules.MOVIE_STREAM)
        assertEquals(2, PointsRules.HIGHLIGHT_ACTION)
        assertEquals(20, PointsRules.EVENT_STREAM)
        assertEquals(0, PointsRules.LIVE_CHANNEL)
        assertEquals(10, PointsRules.COMPLETED_AD_REWARD)
    }

    @Test fun sameItemCooldownEndsAtTwentyFourHours() {
        val firstSpend = 1_000L
        assertTrue(PointsRules.isCooldownActive(firstSpend, firstSpend))
        assertTrue(PointsRules.isCooldownActive(firstSpend, firstSpend + PointsRules.ITEM_SPEND_COOLDOWN_MS - 1))
        assertFalse(PointsRules.isCooldownActive(firstSpend, firstSpend + PointsRules.ITEM_SPEND_COOLDOWN_MS))
        assertFalse(PointsRules.isCooldownActive(null, firstSpend))
        assertTrue(PointsRules.isCooldownActive(firstSpend, firstSpend - 1))
    }

    @Test fun cooldownKeysAreSharedAcrossPlaybackAndDownloadKinds() {
        assertEquals("movie:movie-1", PointsRules.movieCooldownKey("movie-1"))
        assertEquals("highlight:h1", PointsRules.highlightCooldownKey("h1"))
        assertEquals(PointsRules.highlightCooldownKey("h1"), PointsRules.playbackKey(HighlightTarget(
            Highlight("h1", null, "Highlight", "1:00", null, null, null, null, emptyList())
        )))
        assertEquals("event:event-1", PointsRules.eventCooldownKey("event-1"))
    }

    @Test fun affordabilityRejectsNegativeCostsAndInsufficientBalance() {
        assertTrue(PointsRules.canAfford(10, 10))
        assertFalse(PointsRules.canAfford(9, 10))
        assertFalse(PointsRules.canAfford(100, -1))
    }

    @Test fun nearAmountRequiresOneNearAndConvertsOnlyWholePoints() {
        assertEquals(500, PointsRules.pointsForNear("1"))
        assertEquals(750, PointsRules.pointsForNear("1.5"))
        assertEquals(500, PointsRules.pointsForNear("1.001"))
        assertNull(PointsRules.pointsForNear("0.99"))
        assertNull(PointsRules.pointsForNear("1.0000001"))
        assertNull(PointsRules.pointsForNear("1e3"))
    }

    @Test fun demoVerifierAcceptsOnlyExplicitDemoFormat() {
        assertTrue(DemoNearVerifier.verify("DEMO-NEAR-0123456789AB"))
        assertTrue(DemoNearVerifier.verify("demo-near-abcdef012345"))
        assertFalse(DemoNearVerifier.verify("0123456789abcdef0123456789abcdef"))
        assertFalse(DemoNearVerifier.verify("DEMO-NEAR-0123"))
        assertFalse(DemoNearVerifier.verify("DEMO-NEAR-0123456789AG"))
    }

    @Test fun storedDeviceIdIsPreservedAcrossReinitializationAndGeneratedOnlyWhenMissing() {
        assertEquals("existing-device-id", PointsIdentity.getOrCreate("existing-device-id") { "new-id" })
        assertEquals("new-id", PointsIdentity.getOrCreate(null) { "new-id" })
        assertEquals("new-id", PointsIdentity.getOrCreate("") { "new-id" })
    }

    @Test fun hashReferencesRemainDetectableInTheLedger() {
        val tx = PointsTransaction("near-demo:HASH", 500, "Demo NEAR", 100L, "HASH")
        assertTrue(PointsLedger.hasReference(listOf(tx), "HASH"))
        assertFalse(PointsLedger.hasReference(listOf(tx), "OTHER"))
    }

    @Test fun ledgerPreservesDeviceIdAndRejectsNegativeBalanceAndDuplicateTransactions() {
        val originalId = "device-stable-id"
        val debit = PointsTransaction("spend-1", -8, "Movie stream", 100L)
        val credited = PointsLedger.apply(originalId, 10, emptyList(), PointsTransaction("ad-1", 10, "Ad", 50L))!!
        assertEquals(originalId, credited.deviceId)
        assertEquals(20, credited.balance)

        val spent = PointsLedger.apply(credited.deviceId, credited.balance, credited.transactions, debit)!!
        assertEquals(originalId, spent.deviceId)
        assertEquals(12, spent.balance)
        assertEquals("spend-1", spent.transactions.first().id)

        assertNull(PointsLedger.apply(originalId, 2, emptyList(), debit))
        assertNull(PointsLedger.apply(originalId, 20, listOf(debit), debit))
        assertNull(PointsLedger.apply(originalId, Int.MAX_VALUE, emptyList(), PointsTransaction("overflow", 1, "Overflow", 0L)))
    }

    @Test fun movieAndHighlightTargetsUseSpecifiedStreamingCosts() {
        val movie = Movie(
            id = "movie-1", title = "Movie", genre = "Drama", year = 2025, vj = null,
            translated = false, thumbUrl = "", videoUrl = "https://cdn.example/movie.mp4",
            duration = "90m",
        )
        val serverA = StreamServer("A", url = "https://cdn.example/a.mp4")
        val serverB = StreamServer("B", url = "https://cdn.example/b.mp4")
        val movieA = MovieTarget(movie, serverA)
        val movieB = MovieTarget(movie, serverB)
        assertEquals(8, PointsRules.playbackCost(movieA))
        assertEquals(PointsRules.playbackKey(movieA), PointsRules.playbackKey(movieB))

        val highlight = Highlight("h1", null, "Highlight", "1:00", null, null, null, null, listOf(serverA))
        assertEquals(2, PointsRules.playbackCost(HighlightTarget(highlight)))
        assertEquals(10, PointsRules.MOVIE_DOWNLOAD)
        assertEquals(2, PointsRules.HIGHLIGHT_ACTION)
    }

    @Test fun playbackPricingExemptsLiveEventsChannelsAndLocalMovieDownloads() {
        val channel = Channel(
            id = "channel-1", title = "Live channel", category = "Sports", country = "", initials = "LC",
            color1 = "#000000", color2 = "#FFFFFF", program = "Live", videoUrl = "https://example.com/live.m3u8",
        )
        assertEquals(0, PointsRules.playbackCost(ChannelTarget(channel)))

        val team = Team("Team", "", "T")
        val live = Event("live", "football", "league", "live", null, "", team, team, emptyList())
        val upcoming = Event("soon", "football", "league", "upcoming", null, "", team, team, emptyList())
        assertEquals(20, PointsRules.playbackCost(EventTarget(live)))
        assertEquals(0, PointsRules.playbackCost(EventTarget(upcoming)))
        val finished = Event("finished", "football", "league", "finished", null, "", team, team, emptyList())
        assertEquals(0, PointsRules.playbackCost(EventTarget(finished)))

        val localMovie = DownloadItem(
            id = "d1", movieId = "m1", title = "Movie", kind = "movie", seriesTitle = null,
            season = null, episode = null, episodeTitle = null, tvBadge = null, thumbUrl = "",
            videoUrl = "https://example.com/movie.mp4", fileUri = "file:///movie.mp4", fileName = "movie.mp4",
            relativePath = "", mimeType = "video/mp4", totalBytes = 0, downloadedBytes = 0,
            status = DownloadStatus.COMPLETED, error = null, createdAt = 1, updatedAt = 1,
        )
        assertEquals(0, PointsRules.playbackCost(DownloadedTarget.from(localMovie)))
    }
}
