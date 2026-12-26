package com.vaultx.app.data

import android.content.Context
import androidx.core.content.edit
import com.vaultx.app.security.MetadataCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System");

    companion object {
        fun fromName(raw: String?): ThemeMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DARK
    }
}

data class OrganizerSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val appLockEnabled: Boolean = false,
    val walletLockEnabled: Boolean = false,
    val passwordsLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = true,
    val lockTimeoutSeconds: Int = 0,
    val encryptionEnabled: Boolean = true,
    val ocrEnabled: Boolean = true,
    val flagSecureEnabled: Boolean = true,
    val preferGridView: Boolean = false,
    val animationsEnabled: Boolean = true,
    val snowfallEnabled: Boolean = false,
    val recentSearches: List<String> = emptyList(),
    val lastLocalBackupAtMs: Long = 0L,
    val lastLocalBackupName: String? = null
)

object SecurityTimeout {
    val OPTIONS: List<Pair<Int, String>> = listOf(
        0 to "Immediately",
        30 to "30 seconds",
        60 to "1 minute",
        300 to "5 minutes",
        900 to "15 minutes"
    )

    fun labelFor(seconds: Int): String =
        OPTIONS.firstOrNull { it.first == seconds }?.second ?: "Immediately"

    /** Pure check for whether background duration exceeds the user's inactivity lock policy. */
    fun shouldLockAfterBackground(
        nowMs: Long,
        backgroundedAtMs: Long,
        timeoutSeconds: Int
    ): Boolean {
        if (timeoutSeconds <= 0) return true
        if (backgroundedAtMs <= 0L) return true
        val elapsedMs = (nowMs - backgroundedAtMs).coerceAtLeast(0L)
        return elapsedMs >= timeoutSeconds * 1000L
    }

    /**
     * Merges a restored `lockTimeoutSeconds` value safely by keeping the stricter (shorter)
     * non-negative timeout (`0` = lock immediately). Prevents an older backup from silently
     * weakening a tighter auto-lock policy already configured on this device.
     */
    fun mergeRestoredTimeoutSeconds(currentSeconds: Int, restoredSeconds: Int): Int =
        minOf(currentSeconds.coerceAtLeast(0), restoredSeconds.coerceAtLeast(0))
}

class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "vaultx_organizer_prefs",
        Context.MODE_PRIVATE
    )
    private val metadataCipher = MetadataCipher.createDefault()

    private val _settings = MutableStateFlow(load())
    val settings = _settings.asStateFlow()

    private fun load(): OrganizerSettings = OrganizerSettings(
        themeMode = ThemeMode.fromName(prefs.getString(KEY_THEME_MODE, ThemeMode.DARK.name)),
        appLockEnabled = prefs.getBoolean(KEY_APP_LOCK, false),
        walletLockEnabled = prefs.getBoolean(KEY_WALLET_LOCK, false),
        passwordsLockEnabled = prefs.getBoolean(KEY_PASSWORDS_LOCK, false),
        biometricEnabled = prefs.getBoolean(KEY_BIOMETRIC, true),
        lockTimeoutSeconds = prefs.getInt(KEY_LOCK_TIMEOUT_SECS, 0),
        encryptionEnabled = prefs.getBoolean(KEY_ENCRYPTION, true),
        ocrEnabled = prefs.getBoolean(KEY_OCR, true),
        flagSecureEnabled = prefs.getBoolean(KEY_FLAG_SECURE, true),
        preferGridView = prefs.getBoolean(KEY_PREFER_GRID, false),
        animationsEnabled = prefs.getBoolean(KEY_ANIMATIONS_ENABLED, true),
        snowfallEnabled = prefs.getBoolean(KEY_SNOWFALL_ENABLED, false),
        recentSearches = readRecentSearches(),
        lastLocalBackupAtMs = prefs.getLong(KEY_LAST_LOCAL_BACKUP_AT, 0L),
        lastLocalBackupName = prefs.getString(KEY_LAST_LOCAL_BACKUP_NAME, null)
    )

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
        _settings.value = load()
    }

    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_APP_LOCK, enabled) }
        _settings.value = load()
    }

    fun setWalletLockEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_WALLET_LOCK, enabled) }
        _settings.value = load()
    }

    fun setPasswordsLockEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_PASSWORDS_LOCK, enabled) }
        _settings.value = load()
    }

    fun setLockTimeoutSeconds(seconds: Int) {
        prefs.edit { putInt(KEY_LOCK_TIMEOUT_SECS, seconds.coerceAtLeast(0)) }
        _settings.value = load()
    }

    fun recordLocalBackup(fileName: String, timestampMs: Long = System.currentTimeMillis()) {
        prefs.edit {
            putLong(KEY_LAST_LOCAL_BACKUP_AT, timestampMs)
            putString(KEY_LAST_LOCAL_BACKUP_NAME, fileName)
        }
        _settings.value = load()
    }

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_BIOMETRIC, enabled) }
        _settings.value = load()
    }

    fun setEncryptionEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_ENCRYPTION, enabled) }
        _settings.value = load()
    }

    fun setOcrEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_OCR, enabled) }
        _settings.value = load()
    }

    fun setFlagSecureEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_FLAG_SECURE, enabled) }
        _settings.value = load()
    }

    fun setPreferGridView(preferGrid: Boolean) {
        prefs.edit { putBoolean(KEY_PREFER_GRID, preferGrid) }
        _settings.value = load()
    }

    fun setAnimationsEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_ANIMATIONS_ENABLED, enabled) }
        _settings.value = load()
    }

    fun setSnowfallEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SNOWFALL_ENABLED, enabled) }
        _settings.value = load()
    }

    fun addRecentSearch(query: String) {
        val updated = SearchEngine.updateRecentSearches(readRecentSearches(), query)
        saveRecentSearches(updated)
    }

    fun removeRecentSearch(query: String) {
        val updated = readRecentSearches().filterNot { it.equals(query, ignoreCase = true) }
        saveRecentSearches(updated)
    }

    fun clearRecentSearches() {
        saveRecentSearches(emptyList())
    }

    private fun readRecentSearches(): List<String> {
        val stored = prefs.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
        val raw = metadataCipher.decryptIfEncrypted(stored, RECENT_SEARCHES_AAD_CONTEXT)
        if (stored.isNotEmpty() && !MetadataCipher.isEncryptedV2(stored)) {
            val upgraded = metadataCipher.upgradeToV2IfNeeded(stored, RECENT_SEARCHES_AAD_CONTEXT)
            if (upgraded != stored) {
                prefs.edit { putString(KEY_RECENT_SEARCHES, upgraded) }
            }
        }
        if (raw == MetadataCipher.UNREADABLE_FALLBACK) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val value = array.optString(i).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRecentSearches(items: List<String>) {
        val array = JSONArray()
        items.forEach { array.put(it) }
        val encoded = if (items.isEmpty()) "" else metadataCipher.encryptIfPlain(array.toString(), RECENT_SEARCHES_AAD_CONTEXT)
        prefs.edit { putString(KEY_RECENT_SEARCHES, encoded) }
        _settings.value = load()
    }

    companion object {
        private const val RECENT_SEARCHES_AAD_CONTEXT = "prefs|recent_searches_json"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_WALLET_LOCK = "wallet_lock_enabled"
        private const val KEY_PASSWORDS_LOCK = "passwords_lock_enabled"
        private const val KEY_BIOMETRIC = "biometric_enabled"
        private const val KEY_LOCK_TIMEOUT_SECS = "lock_timeout_seconds"
        private const val KEY_ENCRYPTION = "encryption_enabled"
        private const val KEY_OCR = "ocr_enabled"
        private const val KEY_FLAG_SECURE = "flag_secure_enabled"
        private const val KEY_PREFER_GRID = "prefer_grid_view"
        private const val KEY_ANIMATIONS_ENABLED = "animations_enabled"
        private const val KEY_SNOWFALL_ENABLED = "snowfall_enabled"
        private const val KEY_RECENT_SEARCHES = "recent_searches_json"
        private const val KEY_LAST_LOCAL_BACKUP_AT = "last_local_backup_at"
        private const val KEY_LAST_LOCAL_BACKUP_NAME = "last_local_backup_name"
    }
}
