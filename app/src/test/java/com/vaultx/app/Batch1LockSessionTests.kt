package com.vaultx.app

import com.vaultx.app.passwords.passkeys.PasskeyProviderSupport
import com.vaultx.app.security.AuthMethod
import com.vaultx.app.security.AuthSessionManager
import com.vaultx.app.security.PinVerifyResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Batch1LockSessionTests {

    @Test
    fun appLockFormatsPinErrorsAndLockoutRemainingTime() {
        assertNull(VaultViewModel.formatPinVerifyError(PinVerifyResult.Success))
        assertEquals(
            "Incorrect PIN. 3 attempt(s) left.",
            VaultViewModel.formatPinVerifyError(PinVerifyResult.Invalid(remainingBeforeLock = 3))
        )
        assertEquals(
            "Too many attempts. Wait 30s.",
            VaultViewModel.formatPinVerifyError(PinVerifyResult.Invalid(remainingBeforeLock = 0, lockoutMs = 30_000L))
        )
        assertEquals(
            "Too many attempts. Wait 31s.",
            VaultViewModel.formatPinVerifyError(PinVerifyResult.Invalid(remainingBeforeLock = 0, lockoutMs = 30_001L))
        )
        assertEquals(
            "Locked out. Try again in 1s.",
            VaultViewModel.formatPinVerifyError(PinVerifyResult.LockedOut(remainingMs = 250L))
        )
        assertEquals(
            "Locked out. Try again in 45s.",
            VaultViewModel.formatPinVerifyError(PinVerifyResult.LockedOut(remainingMs = 44_100L))
        )
        assertEquals(
            "PIN storage is unavailable or corrupted. Verify with fingerprint if enabled.",
            VaultViewModel.formatPinVerifyError(PinVerifyResult.StorageUnavailable)
        )
    }

    @Test
    fun lockoutExpiryClearsOnlyStaleLockoutError() {
        assertFalse(VaultViewModel.shouldClearExpiredLockoutError(previousRemainingMs = 0L, nextRemainingMs = 0L))
        assertFalse(VaultViewModel.shouldClearExpiredLockoutError(previousRemainingMs = 15_000L, nextRemainingMs = 14_000L))
        assertTrue(VaultViewModel.shouldClearExpiredLockoutError(previousRemainingMs = 1_000L, nextRemainingMs = 0L))
    }

    @Test
    fun credentialSessionGateRequiresUnlockedVaultAndValidSession() {
        var mono = 10_000L
        val session = AuthSessionManager(monoClockMs = { mono })

        // Unauthenticated session fails closed even if vault flag is still true
        assertFalse(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = true, authSession = session, lockTimeoutSeconds = 60))
        assertFalse(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = false, authSession = session, lockTimeoutSeconds = 60))

        // Authenticated active session passes only when vault is also unlocked
        session.markAuthenticated(AuthMethod.MASTER_PASSWORD)
        assertTrue(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = true, authSession = session, lockTimeoutSeconds = 60))
        assertFalse(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = false, authSession = session, lockTimeoutSeconds = 60))

        // Backgrounded within timeout stays valid; exact timeout boundary fails closed
        session.onAppBackgrounded(suppressed = false)
        mono += 29_999L
        assertTrue(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = true, authSession = session, lockTimeoutSeconds = 30))
        mono += 1L
        assertFalse(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = true, authSession = session, lockTimeoutSeconds = 30))

        // Immediate timeout (0s) locks as soon as app goes to background
        session.markAuthenticated(AuthMethod.BIOMETRIC)
        session.onAppBackgrounded(suppressed = false)
        assertFalse(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = true, authSession = session, lockTimeoutSeconds = 0))

        // Explicit invalidation fails closed immediately even with unlocked vault flag
        session.markAuthenticated(AuthMethod.PIN)
        session.invalidate()
        assertFalse(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = true, authSession = session, lockTimeoutSeconds = 300))

        // Suppressed background grace expires at bounded cap
        session.markAuthenticated(AuthMethod.BIOMETRIC)
        session.onAppBackgrounded(suppressed = true)
        mono += AuthSessionManager.DEFAULT_SUPPRESS_GRACE_MS - 1L
        assertTrue(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = true, authSession = session, lockTimeoutSeconds = 30))
        mono += 1L
        assertFalse(PasskeyProviderSupport.isCredentialSessionActive(vaultUnlocked = true, authSession = session, lockTimeoutSeconds = 30))
    }

    @Test
    fun appLockAndCredentialProviderWireBatch1Fixes() {
        val vaultXApp = readProjectFile("app/src/main/java/com/vaultx/app/ui/VaultXApp.kt")
        val lockBlock = vaultXApp.substringAfter("AppLockScreen(").substringBefore("return@VaultXTheme")
        assertTrue("AppLockScreen must call vm.unlockWithPin", lockBlock.contains("vm.unlockWithPin("))
        assertTrue("AppLockScreen must report biometric errors via vm.setAuthError", lockBlock.contains("vm.setAuthError("))
        assertFalse("AppLockScreen must not rely on unreachable SnackbarHost showMessage", lockBlock.contains("vm.showMessage("))

        val serviceFile = readProjectFile("app/src/main/java/com/vaultx/app/passwords/passkeys/VaultXCredentialProviderService.kt")
        assertTrue(serviceFile.contains("PasskeyProviderSupport.isCredentialSessionActive("))
        assertTrue(serviceFile.contains("pwRepo.lock()"))

        val activityFile = readProjectFile("app/src/main/java/com/vaultx/app/passwords/passkeys/PasskeyCredentialActivity.kt")
        assertTrue(activityFile.contains("PasskeyProviderSupport.isCredentialSessionActive("))
        assertTrue(activityFile.contains("lockExpiredCredentialSession()"))
    }

    private fun readProjectFile(relativePath: String): String {
        val direct = File(relativePath)
        if (direct.isFile) return direct.readText()
        val fromModule = File("..", relativePath)
        if (fromModule.isFile) return fromModule.readText()
        error("Could not locate project file: $relativePath")
    }
}
