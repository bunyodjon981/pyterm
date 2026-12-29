package com.example.core

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PremiumStatus(
    val active: Boolean = false,
    val lifetime: Boolean = false,
    val expiresAtMs: Long = 0L,
    val remainingMs: Long = 0L,
    val formattedRemaining: String = "Bepul tarif",
    val wasJustGranted: Boolean = false,
)

/**
 * Dual-anchored offline-safe Premium timer.
 * Stores the last verified server wall time together with monotonic SystemClock.elapsedRealtime()
 * so turning off the internet or rolling back the phone's date cannot extend Premium.
 */
class PremiumManager(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _status = MutableStateFlow(PremiumStatus())
    val status: StateFlow<PremiumStatus> = _status.asStateFlow()

    private var tickerJob: Job? = null
    private var onExpiredCallback: ((String) -> Unit)? = null
    private var activeUid: String = ""
    private var notifiedExpiryForKey: String = ""

    private var cachedActive: Boolean = false
    private var cachedLifetime: Boolean = false
    private var cachedExpiresAtMs: Long = 0L
    private var anchorServerWallMs: Long = 0L
    private var anchorElapsedMs: Long = 0L

    fun loadForUser(uid: String, onExpired: (String) -> Unit) {
        activeUid = uid
        onExpiredCallback = onExpired
        if (uid.isBlank()) {
            stopTicker()
            cachedActive = false
            cachedLifetime = false
            cachedExpiresAtMs = 0L
            _status.value = PremiumStatus()
            return
        }
        val prefix = "u_${uid}_"
        cachedActive = prefs.getBoolean(prefix + "active", false)
        cachedLifetime = prefs.getBoolean(prefix + "lifetime", false)
        cachedExpiresAtMs = prefs.getLong(prefix + "expires_ms", 0L)
        anchorServerWallMs = prefs.getLong(prefix + "anchor_wall", 0L)
        anchorElapsedMs = prefs.getLong(prefix + "anchor_elapsed", 0L)
        notifiedExpiryForKey = prefs.getString(prefix + "expired_notified", "") ?: ""

        recomputeAndEmit()
        startTicker()
    }

    fun updateFromServer(
        account: UserAccount,
        serverWallMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val uid = account.effectiveUid
        if (uid.isBlank()) return false
        val previousActive = activeUid == uid && isCurrentlyActive(estimatedNowMs())
        val nowElapsed = SystemClock.elapsedRealtime()

        activeUid = uid
        cachedActive = account.premiumActive
        cachedLifetime = account.premiumUnlimited
        cachedExpiresAtMs = account.premiumExpiresAtMs
        anchorServerWallMs = maxOf(serverWallMs, anchorServerWallMs)
        // If device rebooted (elapsedRealtime went backwards), reset anchor from current server time
        if (nowElapsed < anchorElapsedMs || anchorElapsedMs == 0L || serverWallMs > 0L) {
            anchorServerWallMs = serverWallMs
            anchorElapsedMs = nowElapsed
        }

        val prefix = "u_${uid}_"
        prefs.edit()
            .putBoolean(prefix + "active", cachedActive)
            .putBoolean(prefix + "lifetime", cachedLifetime)
            .putLong(prefix + "expires_ms", cachedExpiresAtMs)
            .putLong(prefix + "anchor_wall", anchorServerWallMs)
            .putLong(prefix + "anchor_elapsed", anchorElapsedMs)
            .apply()

        val nowActive = isCurrentlyActive(estimatedNowMs())
        recomputeAndEmit()
        startTicker()
        return !previousActive && nowActive
    }

    fun clearSession() {
        stopTicker()
        activeUid = ""
        cachedActive = false
        cachedLifetime = false
        cachedExpiresAtMs = 0L
        _status.value = PremiumStatus()
    }

    fun estimatedNowMs(): Long {
        val deviceNow = System.currentTimeMillis()
        if (anchorServerWallMs <= 0L || anchorElapsedMs <= 0L) return deviceNow
        val currentElapsed = SystemClock.elapsedRealtime()
        if (currentElapsed < anchorElapsedMs) {
            // Device rebooted while offline — use device clock, never go below anchor
            return maxOf(deviceNow, anchorServerWallMs)
        }
        val monotonicNow = anchorServerWallMs + (currentElapsed - anchorElapsedMs)
        return maxOf(deviceNow, monotonicNow)
    }

    private fun isCurrentlyActive(nowMs: Long): Boolean {
        if (!cachedActive) return false
        if (cachedLifetime) return true
        return cachedExpiresAtMs > nowMs
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (true) {
                recomputeAndEmit()
                delay(1000L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun recomputeAndEmit() {
        if (activeUid.isBlank()) {
            _status.value = PremiumStatus()
            return
        }
        val nowMs = estimatedNowMs()
        if (!cachedActive) {
            _status.value = PremiumStatus(active = false, formattedRemaining = "Bepul tarif")
            return
        }
        if (cachedLifetime) {
            _status.value = PremiumStatus(
                active = true,
                lifetime = true,
                expiresAtMs = 0L,
                remainingMs = Long.MAX_VALUE,
                formattedRemaining = "Cheksiz ∞",
            )
            return
        }
        val rem = cachedExpiresAtMs - nowMs
        if (rem > 0L) {
            _status.value = PremiumStatus(
                active = true,
                lifetime = false,
                expiresAtMs = cachedExpiresAtMs,
                remainingMs = rem,
                formattedRemaining = formatDuration(rem),
            )
        } else {
            // Auto-expire locally and notify Firestore once per expiry timestamp
            val key = "${activeUid}_$cachedExpiresAtMs"
            cachedActive = false
            val prefix = "u_${activeUid}_"
            prefs.edit()
                .putBoolean(prefix + "active", false)
                .putString(prefix + "expired_notified", key)
                .apply()
            _status.value = PremiumStatus(
                active = false,
                lifetime = false,
                expiresAtMs = cachedExpiresAtMs,
                remainingMs = 0L,
                formattedRemaining = "Muddati tugagan",
            )
            if (notifiedExpiryForKey != key && cachedExpiresAtMs > 0L) {
                notifiedExpiryForKey = key
                onExpiredCallback?.invoke(activeUid)
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "pyterm_premium_cache_v1"

        fun formatDuration(ms: Long): String {
            if (ms <= 0L) return "00:00:00"
            val totalSeconds = ms / 1000L
            val days = totalSeconds / 86_400L
            val hours = (totalSeconds % 86_400L) / 3_600L
            val minutes = (totalSeconds % 3_600L) / 60L
            val seconds = totalSeconds % 60L
            return if (days > 0L) {
                "${days} kun %02d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%02d:%02d:%02d".format(hours, minutes, seconds)
            }
        }
    }
}
