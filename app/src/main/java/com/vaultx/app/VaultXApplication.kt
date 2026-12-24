package com.vaultx.app

import android.app.Application
import com.vaultx.app.backup.DriveBackupManager
import com.vaultx.app.data.AppPreferences
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.ocr.MlKitOcrEngine
import com.vaultx.app.ocr.OcrEngine
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.PublicSuffixRules
import com.vaultx.app.security.AuthSessionManager
import com.vaultx.app.security.PinManager

class VaultXApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        PublicSuffixRules.ensureLoaded(this)
    }

    val repository by lazy { VaultRepository(this) }
    val preferences by lazy { AppPreferences(this) }
    val pinManager by lazy { PinManager(this) }
    val authSession by lazy { AuthSessionManager() }
    val ocrEngine: OcrEngine by lazy { MlKitOcrEngine() }
    val passwordVault by lazy { PasswordVaultRepository(this) }
    val driveBackupManager by lazy { DriveBackupManager(this) }
}
