package com.vaultx.app.storage

import java.io.File
import java.io.FileOutputStream

/**
 * Crash-safe atomic file writer: writes to a sibling `.tmp` file, flushes/syncs to disk,
 * keeps the previous good copy as `.bak`, then atomically renames into place.
 */
object AtomicFileWriter {
    fun writeBytes(target: File, bytes: ByteArray, keepBackup: Boolean = true) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        val backup = File(target.parentFile, "${target.name}.bak")
        try {
            FileOutputStream(temp).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (keepBackup && target.exists()) {
                if (backup.exists()) backup.delete()
                target.copyTo(backup, overwrite = true)
            }
            if (!temp.renameTo(target)) {
                // Fallback on filesystems where rename over existing fails
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    fun readBytesWithFallback(target: File): ByteArray? {
        if (target.exists() && target.length() > 0L) {
            return runCatching { target.readBytes() }.getOrNull()
        }
        val backup = File(target.parentFile, "${target.name}.bak")
        if (backup.exists() && backup.length() > 0L) {
            return runCatching { backup.readBytes() }.getOrNull()
        }
        return null
    }
}
