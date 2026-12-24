package com.vaultx.app.storage

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Memory-bounded stream reader to prevent OutOfMemoryError DoS when reading untrusted or
 * user-selected content URIs, backup archives, CSV imports, or network responses.
 */
object BoundedStreamReader {
    private const val CHUNK_BYTES = 16 * 1024

    /**
     * Reads at most [maxBytes] from [input]. Throws [IllegalArgumentException] immediately once
     * the stream exceeds [maxBytes] without buffering the remaining payload into heap memory.
     */
    fun readBytesBounded(
        input: InputStream,
        maxBytes: Int,
        limitMessage: String = "Selected file exceeds the maximum allowed size."
    ): ByteArray {
        require(maxBytes >= 0) { "maxBytes must be non-negative." }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(CHUNK_BYTES)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            total += read
            if (total > maxBytes.toLong()) {
                out.reset()
                buf.fill(0)
                throw IllegalArgumentException(limitMessage)
            }
            out.write(buf, 0, read)
        }
        buf.fill(0)
        return out.toByteArray()
    }

    /** Reads a UTF-8 text stream capped strictly at [maxBytes] raw bytes before decoding. */
    fun readTextBounded(
        input: InputStream,
        maxBytes: Int,
        limitMessage: String = "Text file exceeds the maximum allowed size."
    ): String {
        val bytes = readBytesBounded(input, maxBytes, limitMessage)
        return try {
            String(bytes, Charsets.UTF_8)
        } finally {
            bytes.fill(0)
        }
    }
}
