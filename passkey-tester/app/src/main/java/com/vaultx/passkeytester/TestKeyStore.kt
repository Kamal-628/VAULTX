package com.vaultx.passkeytester

import android.content.Context
import org.json.JSONObject

/**
 * Isolated test-only store holding the public key metadata from the last registration.
 * Zero private keys; zero shared storage with VAULTX.
 */
class TestKeyStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("passkey_tester_prefs", Context.MODE_PRIVATE)

    fun load(): StoredTestCredential? {
        val raw = prefs.getString(KEY_LAST_CRED, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            StoredTestCredential(
                credentialIdB64Url = o.getString("id"),
                rpId = o.getString("rpId"),
                userName = o.optString("userName"),
                publicKeySpkiB64Url = o.getString("pubKey"),
                origin = o.optString("origin"),
                lastSignCount = o.optLong("signCount", 0L),
                createdAt = o.optLong("createdAt", 0L)
            )
        }.getOrNull()
    }

    fun save(cred: StoredTestCredential) {
        val json = JSONObject()
            .put("id", cred.credentialIdB64Url)
            .put("rpId", cred.rpId)
            .put("userName", cred.userName)
            .put("pubKey", cred.publicKeySpkiB64Url)
            .put("origin", cred.origin)
            .put("signCount", cred.lastSignCount)
            .put("createdAt", cred.createdAt)
            .toString()
        prefs.edit().putString(KEY_LAST_CRED, json).apply()
    }

    fun updateSignCount(newCount: Long) {
        val cur = load() ?: return
        if (newCount >= cur.lastSignCount) {
            save(cur.copy(lastSignCount = newCount))
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_LAST_CRED).apply()
    }

    companion object {
        private const val KEY_LAST_CRED = "last_test_public_key"
    }
}
