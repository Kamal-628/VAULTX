package com.vaultx.app

import com.vaultx.app.data.OrganizerSettings
import com.vaultx.app.data.SecurityTimeout
import com.vaultx.app.ui.VaultXMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassSecurityTests {

    @Test
    fun securityTimeoutLocksImmediatelyWhenZero() {
        assertTrue(SecurityTimeout.shouldLockAfterBackground(nowMs = 1_000L, backgroundedAtMs = 999L, timeoutSeconds = 0))
        assertTrue(SecurityTimeout.shouldLockAfterBackground(nowMs = 1_000L, backgroundedAtMs = 0L, timeoutSeconds = 0))
    }

    @Test
    fun securityTimeoutRespectsConfiguredInactivityWindow() {
        val leftAt = 100_000L
        assertFalse(SecurityTimeout.shouldLockAfterBackground(nowMs = leftAt + 29_999L, backgroundedAtMs = leftAt, timeoutSeconds = 30))
        assertTrue(SecurityTimeout.shouldLockAfterBackground(nowMs = leftAt + 30_000L, backgroundedAtMs = leftAt, timeoutSeconds = 30))
        assertFalse(SecurityTimeout.shouldLockAfterBackground(nowMs = leftAt + 59_000L, backgroundedAtMs = leftAt, timeoutSeconds = 60))
        assertTrue(SecurityTimeout.shouldLockAfterBackground(nowMs = leftAt + 60_000L, backgroundedAtMs = leftAt, timeoutSeconds = 60))
        // Clock skew backward must stay safe (elapsed clamped >= 0)
        assertFalse(SecurityTimeout.shouldLockAfterBackground(nowMs = leftAt - 5_000L, backgroundedAtMs = leftAt, timeoutSeconds = 30))
        // Missing background timestamp locks defensively
        assertTrue(SecurityTimeout.shouldLockAfterBackground(nowMs = leftAt, backgroundedAtMs = 0L, timeoutSeconds = 30))
    }

    @Test
    fun securityTimeoutLabelsAndDefaultsAreIndependent() {
        assertEquals("Immediately", SecurityTimeout.labelFor(0))
        assertEquals("30 seconds", SecurityTimeout.labelFor(30))
        assertEquals("1 minute", SecurityTimeout.labelFor(60))
        assertEquals("5 minutes", SecurityTimeout.labelFor(300))
        assertEquals("15 minutes", SecurityTimeout.labelFor(900))
        assertEquals("Immediately", SecurityTimeout.labelFor(-1))

        val defaults = OrganizerSettings()
        assertFalse(defaults.appLockEnabled)
        assertFalse(defaults.walletLockEnabled)
        assertFalse(defaults.passwordsLockEnabled)
        assertEquals(0, defaults.lockTimeoutSeconds)
        assertEquals(0L, defaults.lastLocalBackupAtMs)
    }

    @Test
    fun motionTokensStayWithinFastResponsiveRanges() {
        assertTrue(VaultXMotion.PRESS_MS in 100..160)
        assertTrue(VaultXMotion.SMALL_MS in 160..220)
        assertTrue(VaultXMotion.SCREEN_MS in 180..260)
        assertTrue(VaultXMotion.CARD_FLIP_MS in 280..400)
    }
}
