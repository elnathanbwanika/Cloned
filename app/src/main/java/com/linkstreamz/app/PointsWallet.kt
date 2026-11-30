package com.linkstreamz.app

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import android.util.Base64
import java.util.UUID

/** Device-local wallet. Clearing app data/reinstalling intentionally resets this identity and balance. */
object PointsWallet {
    private const val PREFS = "local_points_wallet_v1"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_BALANCE = "balance"
    private const val KEY_TX_COUNT = "transaction_count"
    private const val TX_PREFIX = "transaction_"
    private const val KEY_PROCESSED_HASHES = "processed_demo_hashes"
    private const val COOLDOWN_PREFIX = "item_cooldown_"
    private val lock = Any()
    @Volatile private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(PointsWalletState("", 0, emptyList()))
    val state: StateFlow<PointsWalletState> = _state.asStateFlow()

    fun init(context: Context): PointsWalletState = synchronized(lock) {
        val preferences = preferences(context)
        val storedId = preferences.getString(KEY_DEVICE_ID, null)
        val id = PointsIdentity.getOrCreate(storedId) { UUID.randomUUID().toString() }
        if (storedId.isNullOrBlank() && !preferences.edit().putString(KEY_DEVICE_ID, id).commit()) {
            return@synchronized PointsWalletState("", 0, emptyList())
        }
        load(preferences, id).also { _state.value = it }
    }

    fun snapshot(context: Context): PointsWalletState = synchronized(lock) {
        val preferences = preferences(context)
        val current = init(context)
        load(preferences, current.deviceId).also { _state.value = it }
    }

    /** Atomic idempotent debit. A repeated transaction key never charges twice. */
    fun debit(
        context: Context,
        transactionId: String,
        points: Int,
        reason: String,
        nowMs: Long = System.currentTimeMillis(),
        cooldownKey: String? = null,
    ): DebitResult = synchronized(lock) {
        val preferences = preferences(context)
        val current = init(context)
        if (transactionId.isBlank() || points <= 0) return DebitResult.Invalid
        if (current.transactions.any { it.id == transactionId }) return DebitResult.AlreadyApplied(current)
        val cooldownPreferenceKey = cooldownKey?.takeIf { it.isNotBlank() }?.let(::cooldownPreferenceKey)
        val lastSpentAt = cooldownPreferenceKey?.let { preferences.getLong(it, 0L) }
        if (PointsRules.isCooldownActive(lastSpentAt, nowMs)) return DebitResult.CooldownActive(current)
        if (!PointsRules.canAfford(current.balance, points)) return DebitResult.Insufficient(current)
        val tx = PointsTransaction(transactionId, -points, reason, nowMs, cooldownKey)
        val next = PointsLedger.apply(current.deviceId, current.balance, current.transactions, tx)
            ?: return DebitResult.Invalid
        val persistCooldown: (SharedPreferences.Editor) -> SharedPreferences.Editor = { editor ->
            if (cooldownPreferenceKey != null) editor.putLong(cooldownPreferenceKey, nowMs) else editor
        }
        if (!persist(preferences, next.copy(deviceId = current.deviceId), persistCooldown)) return DebitResult.Invalid
        DebitResult.Applied(_state.value)
    }

    fun isCooldownActive(
        context: Context,
        cooldownKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = synchronized(lock) {
        if (cooldownKey.isBlank()) return@synchronized false
        val storedAt = preferences(context).getLong(cooldownPreferenceKey(cooldownKey), 0L)
        PointsRules.isCooldownActive(storedAt, nowMs)
    }

    private fun cooldownPreferenceKey(cooldownKey: String): String = COOLDOWN_PREFIX +
        Base64.encodeToString(cooldownKey.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)

    /** Atomic credit; [reference] can hold an ad id or validated demo hash. */
    fun credit(
        context: Context,
        transactionId: String,
        points: Int,
        reason: String,
        reference: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): CreditResult = synchronized(lock) {
        val preferences = preferences(context)
        val current = init(context)
        if (transactionId.isBlank() || points <= 0) return CreditResult.Invalid
        if (current.transactions.any { it.id == transactionId }) return CreditResult.AlreadyApplied(current)
        val tx = PointsTransaction(transactionId, points, reason, nowMs, reference)
        val next = PointsLedger.apply(current.deviceId, current.balance, current.transactions, tx)
            ?: return CreditResult.Invalid
        if (!persist(preferences, next.copy(deviceId = current.deviceId))) return CreditResult.Invalid
        CreditResult.Applied(_state.value)
    }

    fun creditDemoNear(
        context: Context,
        hash: String,
        nearAmount: String,
        nowMs: Long = System.currentTimeMillis(),
    ): DemoCreditResult = synchronized(lock) {
        val normalized = hash.trim().uppercase()
        if (!DemoNearVerifier.verify(normalized)) return DemoCreditResult.InvalidHash
        val points = PointsRules.pointsForNear(nearAmount) ?: return DemoCreditResult.InvalidHash
        val preferences = preferences(context)
        val current = init(context)
        val processed = preferences.getStringSet(KEY_PROCESSED_HASHES, emptySet()).orEmpty()
        if (normalized in processed) return DemoCreditResult.Duplicate
        val transactionId = "near-demo:$normalized"
        if (current.transactions.any { it.id == transactionId } || PointsLedger.hasReference(current.transactions, normalized)) return DemoCreditResult.Duplicate
        val tx = PointsTransaction(transactionId, points, "Demo NEAR purchase", nowMs, normalized)
        val next = PointsLedger.apply(current.deviceId, current.balance, current.transactions, tx)
            ?: return DemoCreditResult.InvalidHash
        val updated = processed.toMutableSet().apply { add(normalized) }
        if (!persist(preferences, next, extraEditor = { it.putStringSet(KEY_PROCESSED_HASHES, updated) })) {
            return DemoCreditResult.InvalidHash
        }
        DemoCreditResult.Credited(_state.value)
    }

    private fun preferences(context: Context): SharedPreferences {
        prefs?.let { return it }
        return context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
    }

    private fun load(preferences: SharedPreferences, deviceId: String): PointsWalletState {
        val count = preferences.getInt(KEY_TX_COUNT, 0).coerceIn(0, 5000)
        val transactions = (0 until count).mapNotNull { index ->
            preferences.getString(TX_PREFIX + index, null)?.let(::decodeTransaction)
        }.asReversed()
        val balance = preferences.getInt(KEY_BALANCE, 0).coerceAtLeast(0)
        return PointsWalletState(deviceId, balance, transactions)
    }

    private fun persist(
        preferences: SharedPreferences,
        next: PointsWalletState,
        extraEditor: (SharedPreferences.Editor) -> SharedPreferences.Editor = { it },
    ): Boolean {
        // Re-write a bounded local history for the screen, keeping points/identity durable.
        val entries = next.transactions.take(500).asReversed()
        var editor = preferences.edit().putInt(KEY_BALANCE, next.balance).putInt(KEY_TX_COUNT, entries.size)
        for (i in 0 until preferences.getInt(KEY_TX_COUNT, 0).coerceAtMost(5000)) {
            editor.remove(TX_PREFIX + i)
        }
        entries.forEachIndexed { index, tx -> editor.putString(TX_PREFIX + index, encodeTransaction(tx)) }
        editor = extraEditor(editor)
        if (!editor.commit()) return false
        _state.value = next.copy(transactions = next.transactions.take(500))
        return true
    }

    private fun encodeTransaction(tx: PointsTransaction): String = listOf(
        tx.id, tx.delta.toString(), tx.reason, tx.timestampMs.toString(), tx.reference.orEmpty(),
    ).joinToString("|") { encode(it) }

    private fun decodeTransaction(raw: String): PointsTransaction? = runCatching {
        val fields = raw.split('|').map(::decode)
        if (fields.size != 5) return null
        PointsTransaction(
            id = fields[0], delta = fields[1].toInt(), reason = fields[2],
            timestampMs = fields[3].toLong(), reference = fields[4].ifBlank { null },
        )
    }.getOrNull()

    private fun encode(value: String): String = Base64.encodeToString(value.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
    private fun decode(value: String): String = String(Base64.decode(value, Base64.NO_WRAP), StandardCharsets.UTF_8)
}

sealed interface DebitResult {
    data class Applied(val state: PointsWalletState) : DebitResult
    data class AlreadyApplied(val state: PointsWalletState) : DebitResult
    data class Insufficient(val state: PointsWalletState) : DebitResult
    data class CooldownActive(val state: PointsWalletState) : DebitResult
    data object Invalid : DebitResult
}

sealed interface CreditResult {
    data class Applied(val state: PointsWalletState) : CreditResult
    data class AlreadyApplied(val state: PointsWalletState) : CreditResult
    data object Invalid : CreditResult
}

sealed interface DemoCreditResult {
    data class Credited(val state: PointsWalletState) : DemoCreditResult
    data object Duplicate : DemoCreditResult
    data object InvalidHash : DemoCreditResult
}

/** Explicitly a local demo. Replace only when wallet address and production RPC policy are configured. */
interface NearPaymentVerifier {
    fun verify(hash: String): Boolean
}

object DemoNearVerifier : NearPaymentVerifier {
    private val pattern = Regex("^DEMO-NEAR-[A-F0-9]{12}$")
    override fun verify(hash: String): Boolean = isValidHash(hash)
    fun isValidHash(hash: String): Boolean = pattern.matches(hash.trim().uppercase())
}
