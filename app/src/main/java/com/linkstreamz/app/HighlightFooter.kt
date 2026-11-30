package com.linkstreamz.app

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

private val UTC_ZONE: TimeZone = TimeZone.getTimeZone("UTC")

/** East Africa Time: UTC+3 all year, no daylight saving. */
private val EAT_ZONE: TimeZone = TimeZone.getTimeZone("Africa/Kampala")

private const val MILLIS_PER_DAY = 86_400_000L

/**
 * One calendar day in East Africa Time.
 *
 * [epochDay] is the day number since 1970-01-01, so day differences are a
 * simple subtraction and never depend on the device time zone.
 */
data class EatDate(val year: Int, val month: Int, val day: Int) {
    val epochDay: Long
        get() = GregorianCalendar(UTC_ZONE).apply {
            clear()
            set(year, month - 1, day)
        }.timeInMillis / MILLIS_PER_DAY
}

/** Presentation-only footer content for highlight cards and player headers. */
data class HighlightFooterText(
    val line: String?,
    val contentDescription: String?,
)

object HighlightFooterFormatter {
    private val strictDate = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")

    /**
     * Parses `YYYY-MM-DD` strictly. Missing, blank, malformed or impossible
     * dates (e.g. `2026-02-30`) return null instead of throwing.
     */
    fun parsePlayedAt(value: String?): EatDate? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = strictDate.matchEntire(raw) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        // Round-trip through a non-lenient calendar to reject impossible dates.
        val calendar = GregorianCalendar(UTC_ZONE).apply {
            isLenient = false
            clear()
            set(year, month - 1, day)
        }
        val valid = runCatching { calendar.timeInMillis }.getOrNull() ?: return null
        val check = GregorianCalendar(UTC_ZONE).apply { timeInMillis = valid }
        if (check.get(Calendar.YEAR) != year ||
            check.get(Calendar.MONTH) != month - 1 ||
            check.get(Calendar.DAY_OF_MONTH) != day
        ) return null
        return EatDate(year, month, day)
    }

    /** The EAT calendar day containing [nowMs]. */
    fun eatDay(nowMs: Long): EatDate {
        val calendar = GregorianCalendar(EAT_ZONE).apply { timeInMillis = nowMs }
        return EatDate(
            year = calendar.get(Calendar.YEAR),
            month = calendar.get(Calendar.MONTH) + 1,
            day = calendar.get(Calendar.DAY_OF_MONTH),
        )
    }

    fun format(
        playedAt: String?,
        season: String?,
        nowMs: Long = ServerClock.now(),
    ): HighlightFooterText {
        val played = parsePlayedAt(playedAt)
        val seasonValue = season?.takeIf { it.isNotBlank() }
        if (played == null && seasonValue == null) return HighlightFooterText(null, null)

        val today = eatDay(nowMs)
        val playedMs = played?.let { it.epochDay * MILLIS_PER_DAY }
        val dateText = playedMs?.let { ms ->
            val pattern = if (played?.year == today.year) "d MMM" else "d MMM yyyy"
            formatter(pattern).format(Date(ms))
        }
        val days = played?.let { (today.epochDay - it.epochDay).toInt() }
        val relative = days?.takeIf { it >= 0 }?.let(::relativeText)
        val seasonText = seasonValue?.let { "Season $it" }
        val line = listOfNotNull(dateText, relative, seasonText).joinToString(" · ")

        val description = buildList {
            playedMs?.let { add("Played ${formatter("d MMMM").format(Date(it))}") }
            relative?.let(::add)
            seasonValue?.let { add("season $it") }
        }.joinToString(", ").ifBlank { null }
        return HighlightFooterText(line, description)
    }

    fun relativeText(days: Int): String = when {
        days < 0 -> ""
        days == 0 -> "Today"
        days == 1 -> "Yesterday"
        days <= 29 -> "$days days ago"
        days <= 364 -> {
            val months = days / 30
            "$months ${if (months == 1) "month" else "months"} ago"
        }
        else -> {
            val years = days / 365
            "$years ${if (years == 1) "year" else "years"} ago"
        }
    }

    /** Dated highlights newest first; undated ones keep feed order at the end. */
    fun newestFirst(highlights: List<Highlight>): List<Highlight> = highlights
        .withIndex()
        .sortedWith(
            compareBy<IndexedValue<Highlight>> { parsePlayedAt(it.value.playedAt) == null }
                .thenByDescending { parsePlayedAt(it.value.playedAt)?.epochDay }
                .thenBy { it.value.feedIndex }
                .thenBy { it.index },
        )
        .map { it.value }

    /** Milliseconds until the next EAT midnight, always at least 1 ms. */
    fun eatMidnightDelayMs(nowMs: Long): Long {
        val calendar = GregorianCalendar(EAT_ZONE).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, 1)
        }
        return (calendar.timeInMillis - nowMs).coerceAtLeast(1L)
    }

    // SimpleDateFormat is not thread-safe, so each call gets its own instance.
    private fun formatter(pattern: String): SimpleDateFormat =
        SimpleDateFormat(pattern, Locale.ENGLISH).apply { timeZone = EAT_ZONE }
}
