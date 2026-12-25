package com.vaultx.app

import com.vaultx.app.storage.AtomicFileWriter
import com.vaultx.app.wallet.WalletCardValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.io.SyncFailedException

class WalletSaveCrashRegressionTests {
    @Test
    fun atomicFileWriterIgnoresSyncFailedException() {
        var called = false
        AtomicFileWriter.syncBestEffort {
            called = true
            throw SyncFailedException("fsync rejected by filesystem")
        }
        assertEquals(true, called)
    }

    @Test(expected = IOException::class)
    fun atomicFileWriterRethrowsNonSyncIoException() {
        AtomicFileWriter.syncBestEffort {
            throw IOException("disk full")
        }
    }

    @Test
    fun walletCardValidationAcceptsOptionalFieldsAndRejectsInvalidOnes() {
        assertNull(WalletCardValidation.validate("Main", "HDFC", "Asha Rao", "", ""))
        assertNull(WalletCardValidation.validate("Main", "HDFC", "Asha Rao", "4111222233334444", "08/29"))
        assertEquals(
            "Enter a card nickname.",
            WalletCardValidation.validate("   ", "HDFC", "Asha Rao", "", "")
        )
        assertEquals(
            "Card number must be 12–19 digits or left blank.",
            WalletCardValidation.validate("Main", "HDFC", "Asha Rao", "1234", "")
        )
        assertEquals(
            "Use MM/YY format for expiry.",
            WalletCardValidation.validate("Main", "HDFC", "Asha Rao", "", "13/29")
        )
    }
}
