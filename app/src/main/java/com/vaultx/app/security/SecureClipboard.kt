package com.vaultx.app.security

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Copies sensitive strings (passwords, TOTP codes, usernames) marked EXTRA_IS_SENSITIVE
 * and schedules automatic clipboard clearing after a short delay.
 */
object SecureClipboard {
    const val DEFAULT_CLEAR_MS = 30_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clearJob: Job? = null
    private var lastCopiedToken: String? = null

    fun shouldClearClipboard(expectedToken: String?, currentText: String?): Boolean {
        if (expectedToken.isNullOrEmpty() || currentText == null) return false
        return expectedToken == currentText
    }

    fun copySensitive(
        context: Context,
        label: String,
        value: String,
        sensitive: Boolean = true,
        clearAfterMs: Long = DEFAULT_CLEAR_MS
    ) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, value)
        if (sensitive) {
            clip.description.extras = PersistableBundle().apply {
                val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ClipDescription.EXTRA_IS_SENSITIVE
                } else {
                    "android.content.extra.IS_SENSITIVE"
                }
                putBoolean(key, true)
            }
        }
        manager.setPrimaryClip(clip)

        if (sensitive && clearAfterMs > 0L) {
            lastCopiedToken = value
            clearJob?.cancel()
            clearJob = scope.launch {
                delay(clearAfterMs)
                clearIfUnchanged(manager, lastCopiedToken)
            }
        }
    }

    private fun clearIfUnchanged(manager: ClipboardManager, expected: String?) {
        val current = runCatching {
            manager.primaryClip?.getItemAt(0)?.text?.toString()
        }.getOrNull()
        if (shouldClearClipboard(expected, current)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.clearPrimaryClip()
            } else {
                manager.setPrimaryClip(ClipData.newPlainText("", ""))
            }
            lastCopiedToken = null
        }
    }
}
