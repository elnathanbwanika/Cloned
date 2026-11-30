package com.linkstreamz.app

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** Product pricing and pure wallet decision helpers. All values are integer points. */
object PointsRules {
    const val MOVIE_DOWNLOAD = 10
    const val MOVIE_STREAM = 8
    const val HIGHLIGHT_ACTION = 2
    const val EVENT_STREAM = 20
    const val LIVE_CHANNEL = 0
    const val COMPLETED_AD_REWARD = 10
    const val POINTS_PER_NEAR = 500
    const val MIN_NEAR = 1
    const val ITEM_SPEND_COOLDOWN_MS = 24L * 60L * 60L * 1000L

    fun isCooldownActive(lastSpentAtMs: Long?, nowMs: Long): Boolean =
        lastSpentAtMs != null && (nowMs < lastSpentAtMs || nowMs - lastSpentAtMs < ITEM_SPEND_COOLDOWN_MS)

    fun canAfford(balance: Int, cost: Int): Boolean = cost >= 0 && balance >= cost

    fun downloadCost(kind: String): Int = when (kind) {
        DownloadManager.KIND_HIGHLIGHT -> HIGHLIGHT_ACTION
        "movie" -> MOVIE_DOWNLOAD
        else -> 0
    }

    fun playbackCost(target: PlayerTarget): Int = when (target) {
        is MovieTarget -> MOVIE_STREAM
        is HighlightTarget -> HIGHLIGHT_ACTION
        is EventTarget -> if (MatchClock.status(target.event) == "live") EVENT_STREAM else LIVE_CHANNEL
        is DownloadedTarget -> when (target.sourceItem?.kind) {
            DownloadManager.KIND_HIGHLIGHT -> HIGHLIGHT_ACTION
            else -> 0
        }
        else -> 0
    }

    fun movieCooldownKey(movieId: String): String = "movie:$movieId"
    fun highlightCooldownKey(highlightId: String): String = "highlight:$highlightId"
    fun eventCooldownKey(eventId: String): String = "event:$eventId"

    fun playbackKey(target: PlayerTarget): String? = when (target) {
        is MovieTarget -> movieCooldownKey(target.movie.id)
        is HighlightTarget -> highlightCooldownKey(target.highlight.id)
        is EventTarget -> eventCooldownKey(target.event.id)
        is DownloadedTarget -> target.sourceItem?.takeIf { it.kind == DownloadManager.KIND_HIGHLIGHT }
            ?.let { highlightCooldownKey(it.movieId.removePrefix("hl-")) }
        else -> null
    }

    /** Returns whole-point credit for valid NEAR amounts (at least 1, max 6 decimals). */
    fun pointsForNear(amountText: String): Int? = runCatching {
        val normalized = amountText.trim()
        if (!normalized.matches(Regex("(?:0|[1-9][0-9]*)(?:\\.[0-9]{1,6})?"))) return null
        val amount = BigDecimal(normalized)
        if (amount < BigDecimal.valueOf(MIN_NEAR.toLong())) return null
        amount.multiply(BigDecimal.valueOf(POINTS_PER_NEAR.toLong()))
            .setScale(0, RoundingMode.DOWN)
            .intValueExact()
    }.getOrNull()

    fun formatPoints(points: Int): String = String.format(Locale.US, "%,d", points)
}

object PointsIdentity {
    /** Reuse a stored ID verbatim; generate only when the app-private value is missing. */
    fun getOrCreate(storedId: String?, generate: () -> String): String =
        storedId?.takeIf { it.isNotBlank() } ?: generate()
}

data class PointsTransaction(
    val id: String,
    val delta: Int,
    val reason: String,
    val timestampMs: Long,
    val reference: String? = null,
)

data class PointsWalletState(
    val deviceId: String,
    val balance: Int,
    val transactions: List<PointsTransaction>,
)

/** Pure immutable ledger operation, shared by the persistent wallet and unit tests. */
object PointsLedger {
    fun hasReference(transactions: List<PointsTransaction>, reference: String): Boolean =
        transactions.any { it.reference == reference }

    fun apply(
        deviceId: String,
        balance: Int,
        transactions: List<PointsTransaction>,
        transaction: PointsTransaction,
    ): PointsWalletState? {
        if (deviceId.isBlank() || balance < 0 || transaction.id.isBlank()) return null
        if (transactions.any { it.id == transaction.id }) return null
        val next = balance.toLong() + transaction.delta.toLong()
        if (transaction.delta == 0 || next < 0 || next > Int.MAX_VALUE) return null
        return PointsWalletState(deviceId, next.toInt(), listOf(transaction) + transactions)
    }
}
