package com.vaultx.app.storage

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Memory-bounded stream reader to prevent OutOfMemoryError DoS when reading untrusted or
 * user-selected content URIs, backup archives, CSV imports, or network responses.
 */
object BoundedStreamReader {
    private const val CHUNK_BYTES = 16 * 1024

    /**
     * Copies at most [maxBytes] from [input] to [output]. Throws [IllegalArgumentException]
     * immediately once the stream exceeds [maxBytes] without buffering the full payload in heap.
     */
    fun copyStreamBounded(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long,
        limitMessage: String = "Selected file exceeds the maximum allowed size."
    ): Long {
        require(maxBytes >= 0L) { "maxBytes must be non-negative." }
        val buf = ByteArray(CHUNK_BYTES)
        var total = 0L
        return try {
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException(limitMessage)
                }
                output.write(buf, 0, read)
            }
            total
        } finally {
            buf.fill(0)
        }
    }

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
        return try {
            copyStreamBounded(input, out, maxBytes.toLong(), limitMessage)
            out.toByteArray()
        } catch (e: IllegalArgumentException) {
            out.reset()
            throw e
        }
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
