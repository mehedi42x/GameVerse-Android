package com.gameverse.app.data.download

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * SHA-256 helpers shared by the delta path. `HttpGameDownloadManager`
 * keeps its own private copy today; this is the reusable one for new
 * code (same streaming, 64 KiB buffer, lowercase hex).
 */
object Sha256 {
    private val HEX_64 = Regex("[0-9a-fA-F]{64}")

    fun isHexDigest(value: String?): Boolean = value != null && HEX_64.matches(value)

    fun hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** False for a missing file or a malformed expected digest. */
    fun matches(
        file: File,
        expectedHex: String?
    ): Boolean {
        if (!file.isFile || !isHexDigest(expectedHex)) return false
        return try {
            hex(file).equals(expectedHex, ignoreCase = true)
        } catch (e: Exception) {
            false
        }
    }

    fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0 || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return null
        }
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}

/**
 * Atomic file replacement: the new content is fully written (and
 * fsynced) under a temporary name in the SAME directory, then renamed
 * over the target. A crash at any point leaves either the complete
 * old file or the complete new file — never a torn one. This is the
 * only way delta output (or a fallback full package) may replace an
 * installed package; patching in place is forbidden.
 */
object AtomicFiles {
    /**
     * Rename [temp] over [target] atomically. Both must live in the
     * same directory (the caller creates the temp there). Returns
     * false without touching [target] when the rename cannot happen;
     * [temp] is left in place for the caller to delete/inspect.
     */
    fun replace(
        temp: File,
        target: File
    ): Boolean {
        if (!temp.isFile) return false
        target.parentFile?.mkdirs()
        // java.nio.file needs API 26; minSdk 24 uses rename fallback
        // (same-directory rename is atomic on Android/Linux).
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return renameFallback(temp, target)
        }
        return try {
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            true
        } catch (e: AtomicMoveNotSupportedException) {
            // Same-directory rename is atomic on Android/Linux even
            // when the NIO provider declines to promise it.
            renameFallback(temp, target)
        } catch (e: Exception) {
            renameFallback(temp, target)
        }
    }

    private fun renameFallback(
        temp: File,
        target: File
    ): Boolean {
        // File.renameTo cannot replace an existing file on every
        // filesystem; move the old file aside first so a failed
        // rename can still restore it instead of losing the package.
        if (!target.exists()) return temp.renameTo(target)
        val backup = File(target.parentFile, target.name + ".old-" + System.nanoTime())
        if (!target.renameTo(backup)) return false
        if (temp.renameTo(target)) {
            backup.delete()
            return true
        }
        backup.renameTo(target) // restore; target was never torn
        return false
    }

    /** Flush file data to storage before an atomic rename over it. */
    fun sync(file: File) {
        try {
            FileOutputStream(file, true).use { it.fd.sync() }
        } catch (e: Exception) {
            // Best effort: rename atomicity still holds without fsync;
            // only power-loss durability is reduced.
        }
    }
}
