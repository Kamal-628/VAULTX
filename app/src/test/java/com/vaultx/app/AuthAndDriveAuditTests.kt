package com.vaultx.app

import com.vaultx.app.backup.DriveAuthExpiredException
import com.vaultx.app.backup.DriveHttpResponse
import com.vaultx.app.backup.DriveHttpTransport
import com.vaultx.app.backup.GoogleDriveAuthResult
import com.vaultx.app.backup.GoogleDriveClient
import com.vaultx.app.backup.UnconfiguredGoogleDriveAuthProvider
import com.vaultx.app.passwords.PasswordVaultPayload
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.security.AuthMethod
import com.vaultx.app.security.AuthSessionManager
import com.vaultx.app.security.PortableCrypto
import com.vaultx.app.wallet.WalletBankCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AuthAndDriveAuditTests {

    @Test
    fun singleBiometricAuthEstablishesOneSharedSession() {
        var mono = 10_000L
        val session = AuthSessionManager(monoClockMs = { mono })
        assertFalse(session.isAuthenticated)

        // Single fingerprint unlock establishes shared session across App, Wallet, and Passwords
        session.markAuthenticated(AuthMethod.BIOMETRIC)
        assertTrue(session.isAuthenticated)
        assertEquals(AuthMethod.BIOMETRIC, session.state.value.method)
        assertTrue(session.isSessionValid(timeoutSeconds = 60))

        // Navigating away and returning within timeout keeps session valid (no duplicate prompt)
        session.onAppBackgrounded()
        mono += 25_000L
        assertFalse(session.onAppResumed(timeoutSeconds = 60))
        assertTrue(session.isAuthenticated)

        // Exceeding timeout invalidates session reliably
        session.onAppBackgrounded()
        mono += 60_000L
        assertTrue(session.onAppResumed(timeoutSeconds = 60))
        assertFalse(session.isAuthenticated)
    }

    @Test
    fun monotonicSessionHandlesClockSkewAndExplicitLockAndProcessDeath() {
        var mono = 500_000L
        val session = AuthSessionManager(monoClockMs = { mono })
        session.markAuthenticated(AuthMethod.PIN)
        session.onAppBackgrounded()

        // Monotonic elapsed = 0 even if clock source went backward defensively
        mono -= 10_000L
        assertFalse(AuthSessionManager.isExpired(mono, 500_000L, timeoutSeconds = 30))

        // Explicit Lock Now clears session immediately
        session.invalidate()
        assertFalse(session.isAuthenticated)
        assertEquals(AuthMethod.NONE, session.state.value.method)

        // Immediate timeout (0s) always locks after background
        session.markAuthenticated(AuthMethod.BIOMETRIC)
        session.onAppBackgrounded()
        assertTrue(session.onAppResumed(timeoutSeconds = 0))
        assertFalse(session.isAuthenticated)

        // Process recreation creates a fresh AuthSessionManager -> always locked
        val recreated = AuthSessionManager(monoClockMs = { 999_999L })
        assertFalse(recreated.isAuthenticated)
    }

    @Test
    fun bankCardFieldsAreNeverPlaintextInEncryptedEnvelope() {
        val secretNumber = "6521445566778899"
        val secretHolder = "SYNTHETIC CARDHOLDER"
        val secretBank = "EXAMPLE TEST BANK"
        val payload = PasswordVaultPayload(
            walletCards = listOf(
                WalletBankCard(
                    id = "card_enc_test",
                    title = "Travel Card",
                    bank = secretBank,
                    holder = secretHolder,
                    number = secretNumber,
                    expiry = "09/29",
                    network = "RuPay",
                    notes = "PRIVATE_NOTE_TOKEN"
                )
            )
        )
        val plain = PasswordVaultRepository.serializePayload(payload).toByteArray(Charsets.UTF_8)
        val (env, _) = PortableCrypto.sealWithNewKey(
            plaintext = plain,
            password = "StrongCard!Password2026".toCharArray(),
            format = PasswordVaultRepository.FORMAT,
            version = PasswordVaultRepository.VERSION,
            keyAad = PasswordVaultRepository.KEY_AAD,
            dataAad = PasswordVaultRepository.DATA_AAD,
            iterations = 100_000
        )
        val persistedText = PasswordVaultRepository.encodeEnvelope(env)

        assertFalse(persistedText.contains(secretNumber))
        assertFalse(persistedText.contains(secretHolder))
        assertFalse(persistedText.contains(secretBank))
        assertFalse(persistedText.contains("PRIVATE_NOTE_TOKEN"))

        // Verify masking helper
        assertEquals("••••  ••••  ••••  8899", payload.walletCards[0].maskedNumber())
        assertEquals("Reference card", payload.walletCards[0].copy(number = "").maskedNumber())
    }

    @Test
    fun googleDriveAuth401AndUnconfiguredProviderBehaveHonestly() {
        val unconfigured = UnconfiguredGoogleDriveAuthProvider()
        assertFalse(unconfigured.isConfigured)
        val result = unconfigured.requestAuthorization()
        assertTrue(result is GoogleDriveAuthResult.NotConfigured)
        val nc = result as GoogleDriveAuthResult.NotConfigured
        assertTrue(nc.requiredDependency.contains("play-services-auth"))

        val transport401 = object : DriveHttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: ByteArray?
            ): DriveHttpResponse = DriveHttpResponse(401, """{"error":"unauthorized"}""".toByteArray())
        }
        val client = GoogleDriveClient(transport = transport401, maxRetries = 1)
        try {
            client.ensureBackupFolder("expired-token")
            fail("Expected DriveAuthExpiredException on HTTP 401")
        } catch (_: DriveAuthExpiredException) {
            // Expected
        }

        // Reject uploading non-.vaultx files
        try {
            client.uploadEncryptedBackup("tok", "folder", "plain.db", byteArrayOf(1, 2))
            fail("Expected IllegalArgumentException for non-.vaultx filename")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
