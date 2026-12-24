package com.vaultx.app.security

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AuthMethod {
    NONE,
    BIOMETRIC,
    PIN,
    MASTER_PASSWORD
}

data class AuthSessionState(
    val isAuthenticated: Boolean = false,
    val method: AuthMethod = AuthMethod.NONE,
    val authenticatedAtMonoMs: Long = 0L,
    val backgroundedAtMonoMs: Long = 0L,
    val suppressedAtMonoMs: Long = 0L
)

/**
 * Central, process-scoped, in-memory authentication session manager.
 *
 * Security & UX guarantees:
 * - Uses a monotonic clock (`SystemClock.elapsedRealtime()`) so manual clock/NTP changes
 *   cannot extend or bypass session expiry.
 * - Never persisted to disk or SavedStateHandle — process death always requires fresh authentication.
 * - One successful authentication (fingerprint, PIN, or master password) establishes a single
 *   session recognized by App Lock, Wallet Lock, Passwords Lock, and sensitive reveal/copy actions,
 *   eliminating duplicate prompts while navigating between protected screens.
 */
class AuthSessionManager(
    private val monoClockMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private val _state = MutableStateFlow(AuthSessionState())
    val state = _state.asStateFlow()

    val isAuthenticated: Boolean
        get() = _state.value.isAuthenticated

    fun markAuthenticated(method: AuthMethod) {
        if (method == AuthMethod.NONE) return
        _state.value = AuthSessionState(
            isAuthenticated = true,
            method = method,
            authenticatedAtMonoMs = monoClockMs(),
            backgroundedAtMonoMs = 0L
        )
    }

    /**
     * Records when the app entered the background using monotonic uptime.
     * When [suppressed] is true (e.g., launching a file picker, share sheet, or biometric prompt),
     * background time is STILL recorded so abandoning the external activity cannot bypass locking
     * beyond the bounded [DEFAULT_SUPPRESS_GRACE_MS] grace window.
     */
    fun onAppBackgrounded(suppressed: Boolean = false) {
        val current = _state.value
        if (!current.isAuthenticated) return
        val now = monoClockMs()
        _state.value = current.copy(
            backgroundedAtMonoMs = now,
            suppressedAtMonoMs = if (suppressed) now else 0L
        )
    }

    /**
     * Checks monotonic background duration against [timeoutSeconds] (or bounded grace window when
     * backgrounding was initiated by an in-app external intent/prompt).
     * Returns `true` if the session was expired & invalidated (caller should lock UI, vaults & caches).
     */
    fun onAppResumed(
        timeoutSeconds: Int,
        suppressGraceMs: Long = DEFAULT_SUPPRESS_GRACE_MS
    ): Boolean {
        val current = _state.value
        if (!current.isAuthenticated) return true
        val leftAt = current.backgroundedAtMonoMs
        if (leftAt <= 0L) return false

        val now = monoClockMs()
        val expired = if (current.suppressedAtMonoMs > 0L) {
            isSuppressedExpired(
                nowMonoMs = now,
                backgroundedAtMonoMs = leftAt,
                timeoutSeconds = timeoutSeconds,
                suppressGraceMs = suppressGraceMs
            )
        } else {
            isExpired(
                nowMonoMs = now,
                backgroundedAtMonoMs = leftAt,
                timeoutSeconds = timeoutSeconds
            )
        }
        if (expired) {
            invalidate()
            return true
        }
        _state.value = current.copy(backgroundedAtMonoMs = 0L, suppressedAtMonoMs = 0L)
        return false
    }

    fun isSessionValid(
        timeoutSeconds: Int,
        suppressGraceMs: Long = DEFAULT_SUPPRESS_GRACE_MS
    ): Boolean {
        val current = _state.value
        if (!current.isAuthenticated) return false
        val leftAt = current.backgroundedAtMonoMs
        if (leftAt <= 0L) return true
        val now = monoClockMs()
        return if (current.suppressedAtMonoMs > 0L) {
            !isSuppressedExpired(now, leftAt, timeoutSeconds, suppressGraceMs)
        } else {
            !isExpired(now, leftAt, timeoutSeconds)
        }
    }

    /** Immediately clears the authenticated session (Lock Now, security reset, key invalidation). */
    fun invalidate() {
        _state.value = AuthSessionState()
    }

    companion object {
        const val DEFAULT_SUPPRESS_GRACE_MS = 120_000L // 2-minute cap for external pickers / shares / prompts

        fun isExpired(
            nowMonoMs: Long,
            backgroundedAtMonoMs: Long,
            timeoutSeconds: Int
        ): Boolean {
            if (timeoutSeconds <= 0) return true
            if (backgroundedAtMonoMs <= 0L) return true
            val elapsedMs = (nowMonoMs - backgroundedAtMonoMs).coerceAtLeast(0L)
            return elapsedMs >= timeoutSeconds * 1000L
        }

        fun isSuppressedExpired(
            nowMonoMs: Long,
            backgroundedAtMonoMs: Long,
            timeoutSeconds: Int,
            suppressGraceMs: Long = DEFAULT_SUPPRESS_GRACE_MS
        ): Boolean {
            if (backgroundedAtMonoMs <= 0L) return true
            val elapsedMs = (nowMonoMs - backgroundedAtMonoMs).coerceAtLeast(0L)
            val allowedMs = maxOf(timeoutSeconds.coerceAtLeast(0) * 1000L, suppressGraceMs.coerceAtLeast(0L))
            return elapsedMs >= allowedMs
        }
    }
}
