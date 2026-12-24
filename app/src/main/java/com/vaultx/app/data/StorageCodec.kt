package com.vaultx.app.data

import android.content.Context
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.InputStream
import java.io.OutputStream

/**
 * Abstraction for storing imported document bytes either as app-private plain files (default)
 * or encrypted with Tink StreamingAead (optional Privacy Mode).
 */
interface StorageCodec {
    val isEncrypted: Boolean
    fun wrapOutput(rawOut: OutputStream, aad: ByteArray): OutputStream
    fun wrapInput(rawIn: InputStream, aad: ByteArray): InputStream
}

class PlainStorageCodec : StorageCodec {
    override val isEncrypted: Boolean = false
    override fun wrapOutput(rawOut: OutputStream, aad: ByteArray): OutputStream = rawOut
    override fun wrapInput(rawIn: InputStream, aad: ByteArray): InputStream = rawIn
}

class TinkStorageCodec(context: Context) : StorageCodec {
    override val isEncrypted: Boolean = true

    private val aead: StreamingAead by lazy {
        StreamingAeadConfig.register()
        val keyset = AndroidKeysetManager.Builder()
            .withSharedPref(context.applicationContext, "streaming_keyset", "vaultx_keys")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM_HKDF_4KB"))
            .withMasterKeyUri("android-keystore://vaultx_documents_master")
            .build()
        check(keyset.isUsingKeystore) {
            "Hardware-backed key storage is unavailable on this device."
        }
        keyset.keysetHandle.getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)
    }

    override fun wrapOutput(rawOut: OutputStream, aad: ByteArray): OutputStream =
        aead.newEncryptingStream(rawOut, aad)

    override fun wrapInput(rawIn: InputStream, aad: ByteArray): InputStream =
        aead.newDecryptingStream(rawIn, aad)
}
