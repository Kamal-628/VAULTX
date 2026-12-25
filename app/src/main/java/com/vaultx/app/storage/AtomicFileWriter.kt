package com.vaultx.app.storage

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.SyncFailedException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Crash-safe atomic file writer:
 * 1. Writes the new payload to a sibling `.tmp` file, flushes, and `fsync`s it.
 * 2. When `keepBackup` is true and a non-empty [target] exists, copies [target] to `.bak.tmp`,
 *    flushes/`fsync`s it, and atomically swaps `.bak.tmp` -> `.bak` (never deletes the only
 *    recoverable `.bak` before the replacement is synced on disk).
 * 3. Atomically moves `.tmp` -> [target] and best-effort `fsync`s the parent directory.
 */
object AtomicFileWriter {
    fun writeBytes(target: File, bytes: ByteArray, keepBackup: Boolean = true) {
        val parent = target.parentFile
        parent?.mkdirs()
        val temp = File(parent, "${target.name}.tmp")
        val backupTemp = File(parent, "${target.name}.bak.tmp")
        val backup = File(parent, "${target.name}.bak")
        try {
            writeAndSync(temp, bytes)

            if (keepBackup && target.exists() && target.length() > 0L) {
                copyAndSync(target, backupTemp)
                moveAtomically(backupTemp, backup)
                syncDirectory(parent)
            }

            moveAtomically(temp, target)
            syncDirectory(parent)
        } catch (e: Exception) {
            runCatching { temp.delete() }
            runCatching { backupTemp.delete() }
            throw e
        }
    }

    /**
     * Reads [target], falling back to `.bak` when [target] is missing, empty, unreadable, or
     * fails the optional [isValid] integrity predicate (e.g., corrupted non-empty JSON/envelope).
     */
    fun readBytesWithFallback(
        target: File,
        isValid: ((ByteArray) -> Boolean)? = null
    ): ByteArray? {
        if (target.exists() && target.length() > 0L) {
            val primary = runCatching { target.readBytes() }.getOrNull()
            if (primary != null && (isValid == null || isValid(primary))) {
                return primary
            }
        }
        val backup = File(target.parentFile, "${target.name}.bak")
        if (backup.exists() && backup.length() > 0L) {
            val fallback = runCatching { backup.readBytes() }.getOrNull()
            if (fallback != null && (isValid == null || isValid(fallback))) {
                return fallback
            }
        }
        return null
    }

    private fun writeAndSync(dest: File, bytes: ByteArray) {
        FileOutputStream(dest).use { fos ->
            fos.write(bytes)
            fos.flush()
            syncBestEffort { fos.fd.sync() }
        }
    }

    private fun copyAndSync(src: File, dest: File) {
        FileInputStream(src).use { fis ->
            FileOutputStream(dest).use { fos ->
                fis.copyTo(fos)
                fos.flush()
                syncBestEffort { fos.fd.sync() }
            }
        }
    }

    internal fun syncBestEffort(sync: () -> Unit) {
        try {
            sync()
        } catch (_: SyncFailedException) {
            // Some Android filesystems (e.g., F2FS/emulated storage) intermittently reject fsync.
            // Data is already flushed to the sibling temp file and swapped atomically with .bak intact.
        }
    }

    private fun moveAtomically(src: File, dest: File) {
        val moved = runCatching {
            Files.move(
                src.toPath(),
                dest.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            true
        }.getOrElse {
            runCatching {
                Files.move(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                true
            }.getOrDefault(false)
        }
        if (!moved && !src.renameTo(dest)) {
            throw java.io.IOException("Atomic rename failed for ${dest.name}; existing file preserved.")
        }
    }

    private fun syncDirectory(dir: File?) {
        if (dir == null || !dir.isDirectory) return
        runCatching {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { channel ->
                channel.force(true)
            }
        }
    }
}
