package com.linkstreamz.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

class HighlightFooterTest {

    private val eat: TimeZone = TimeZone.getTimeZone("Africa/Kampala")

    /** A wall-clock instant in East Africa Time. */
    private fun eatMs(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        GregorianCalendar(eat).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }.timeInMillis

    private fun highlight(
        id: String,
        playedAt: String? = null,
        season: String? = null,
    ) = Highlight(
        id = id,
        eventId = null,
        title = "Highlight $id",
        duration = "2:00",
        dateMs = null,
        thumb = null,
        home = null,
        away = null,
        servers = emptyList(),
        playedAt = playedAt,
        season = season,
    )

    // ── Relative-time boundaries ────────────────────────────────────────────

    @Test
    fun relativeTextCoversEveryBoundary() {
        assertEquals("Today", HighlightFooterFormatter.relativeText(0))
        assertEquals("Yesterday", HighlightFooterFormatter.relativeText(1))
        assertEquals("2 days ago", HighlightFooterFormatter.relativeText(2))
        assertEquals("29 days ago", HighlightFooterFormatter.relativeText(29))
        assertEquals("1 month ago", HighlightFooterFormatter.relativeText(30))
        assertEquals("1 month ago", HighlightFooterFormatter.relativeText(59))
        assertEquals("2 months ago", HighlightFooterFormatter.relativeText(60))
        assertEquals("12 months ago", HighlightFooterFormatter.relativeText(364))
        assertEquals("1 year ago", HighlightFooterFormatter.relativeText(365))
        assertEquals("2 years ago", HighlightFooterFormatter.relativeText(800))
    }

    @Test
    fun boundaryDaysProduceTheExpectedFooter() {
        val now = eatMs(2026, 12, 31)
        fun lineForDays(days: Int): String? {
            val played = GregorianCalendar(eat).apply {
                timeInMillis = now
                add(Calendar.DAY_OF_MONTH, -days)
            }
            val playedAt = String.format(
                java.util.Locale.ROOT,
                "%04d-%02d-%02d",
                played.get(Calendar.YEAR),
                played.get(Calendar.MONTH) + 1,
                played.get(Calendar.DAY_OF_MONTH),
            )
            return HighlightFooterFormatter.format(playedAt, null, now).line
        }
        assertEquals("31 Dec · Today", lineForDays(0))
        assertEquals("30 Dec · Yesterday", lineForDays(1))
        assertEquals("29 Dec · 2 days ago", lineForDays(2))
        assertEquals("2 Dec · 29 days ago", lineForDays(29))
        assertEquals("1 Dec · 1 month ago", lineForDays(30))
        assertEquals("2 Nov · 1 month ago", lineForDays(59))
        assertEquals("1 Nov · 2 months ago", lineForDays(60))
        assertEquals("1 Jan · 12 months ago", lineForDays(364))
        assertEquals("31 Dec 2025 · 1 year ago", lineForDays(365))
        assertEquals("22 Oct 2024 · 2 years ago", lineForDays(800))
    }

    // ── Full line and accessibility text ────────────────────────────────────

    @Test
    fun footerShowsDateRelativeTimeAndSeason() {
        val footer = HighlightFooterFormatter.format(
            playedAt = "2026-11-26",
            season = "2026/27",
            nowMs = eatMs(2026, 12, 1),
        )
        assertEquals("26 Nov · 5 days ago · Season 2026/27", footer.line)
        assertEquals("Played 26 November, 5 days ago, season 2026/27", footer.contentDescription)
    }

    @Test
    fun previousYearDateIncludesTheYear() {
        val footer = HighlightFooterFormatter.format(
            playedAt = "2025-12-20",
            season = null,
            nowMs = eatMs(2026, 1, 5),
        )
        assertEquals("20 Dec 2025 · 16 days ago", footer.line)
    }

    @Test
    fun futureDateOmitsTheAgoPart() {
        val footer = HighlightFooterFormatter.format(
            playedAt = "2026-12-05",
            season = "2026/27",
            nowMs = eatMs(2026, 12, 1),
        )
        assertEquals("5 Dec · Season 2026/27", footer.line)
    }

    // ── Missing / invalid metadata ──────────────────────────────────────────

    @Test
    fun missingDateShowsOnlyTheSeason() {
        val footer = HighlightFooterFormatter.format(null, "2026/27", eatMs(2026, 12, 1))
        assertEquals("Season 2026/27", footer.line)
        assertEquals("season 2026/27", footer.contentDescription)
    }

    @Test
    fun missingSeasonShowsDateAndRelativeTime() {
        val footer = HighlightFooterFormatter.format("2026-11-26", null, eatMs(2026, 12, 1))
        assertEquals("26 Nov · 5 days ago", footer.line)
    }

    @Test
    fun bothMissingProducesNoFooterAtAll() {
        val footer = HighlightFooterFormatter.format(null, null, eatMs(2026, 12, 1))
        assertNull(footer.line)
        assertNull(footer.contentDescription)
        assertNull(HighlightFooterFormatter.format("", " ", eatMs(2026, 12, 1)).line)
    }

    @Test
    fun invalidDateIsTreatedAsMissingAndNeverThrows() {
        val now = eatMs(2026, 12, 1)
        listOf("2026-02-30", "26/11/2026", "not-a-date", "2026-13-01", "2026-1-1", "   ")
            .forEach { invalid ->
                assertEquals(
                    "season only for $invalid",
                    "Season 2026/27",
                    HighlightFooterFormatter.format(invalid, "2026/27", now).line,
                )
                assertNull(HighlightFooterFormatter.format(invalid, null, now).line)
            }
    }

    // ── EAT midnight rollover ───────────────────────────────────────────────

    @Test
    fun theDayChangesAtMidnightEat() {
        val playedAt = "2026-11-30"
        assertEquals(
            "30 Nov · Today",
            HighlightFooterFormatter.format(playedAt, null, eatMs(2026, 11, 30, 23, 59)).line,
        )
        assertEquals(
            "30 Nov · Yesterday",
            HighlightFooterFormatter.format(playedAt, null, eatMs(2026, 12, 1, 0, 0)).line,
        )
    }

    @Test
    fun midnightDelayTargetsTheNextEatMidnight() {
        val now = eatMs(2026, 12, 1, 23, 0)
        assertEquals(60L * 60L * 1000L, HighlightFooterFormatter.eatMidnightDelayMs(now))
    }

    // ── Ordering ────────────────────────────────────────────────────────────

    @Test
    fun newestFirstPutsUndatedHighlightsLastInFeedOrder() {
        val ordered = HighlightFooterFormatter.newestFirst(
            listOf(
                highlight("undated-a"),
                highlight("old", playedAt = "2025-01-10"),
                highlight("newest", playedAt = "2026-11-26"),
                highlight("undated-b"),
                highlight("tie", playedAt = "2026-11-26"),
                highlight("invalid", playedAt = "2026-02-30"),
            ),
        )
        assertEquals(
            listOf("newest", "tie", "old", "undated-a", "undated-b", "invalid"),
            ordered.map { it.id },
        )
    }
}
