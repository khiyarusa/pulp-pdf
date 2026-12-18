package dev.pumpkinlabs.pulp.core.data.util

import dev.pumpkinlabs.pulp.core.common.backup.Hashing
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlin.math.roundToInt

object FileUtils {
    /**
     * Writes [bytes] to a sibling temp file, fsyncs it, then atomically renames it over [target].
     * A crash can leave at most an orphaned .tmp file, never a partial target.
     */
    @Throws(IOException::class)
    fun atomicWrite(target: File, bytes: ByteArray, fsync: Boolean = true) {
        target.parentFile?.mkdirs()
        val dir = target.parentFile ?: throw IOException("Target has no parent directory")
        val tmp = try {
            File.createTempFile(target.name + ".", ".tmp", dir)
        } catch (e: IOException) {
            throw IOException("Could not create temporary file", e)
        }
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                if (fsync) out.fd.sync()
            }
            replaceAtomically(tmp, target)
        } catch (t: Throwable) {
            tmp.delete()
            throw if (t is IOException) t else IOException(t.message, t)
        }
    }

    @Throws(IOException::class)
    fun atomicWriteStream(target: File, fsync: Boolean = true, writer: (OutputStream) -> Unit) {
        target.parentFile?.mkdirs()
        val dir = target.parentFile ?: throw IOException("Target has no parent directory")
        val tmp = try {
            File.createTempFile(target.name + ".", ".tmp", dir)
        } catch (e: IOException) {
            throw IOException("Could not create temporary file", e)
        }
        try {
            FileOutputStream(tmp).use { out ->
                writer(out)
                out.flush()
                if (fsync) out.fd.sync()
            }
            replaceAtomically(tmp, target)
        } catch (t: Throwable) {
            tmp.delete()
            throw if (t is IOException) t else IOException(t.message, t)
        }
    }

    fun replaceAtomically(tmp: File, target: File) {
        // On Android/Linux rename replaces the existing path atomically; only fall back to
        // delete+rename on filesystems where that is not supported.
        if (tmp.renameTo(target)) return
        if (target.exists() && !target.delete()) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
            return
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    fun sha256File(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            Hashing.toHex(digest.digest())
        } catch (e: IOException) {
            null
        }
    }

    fun sha256Stream(input: InputStream, limitBytes: Long = Long.MAX_VALUE): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(128 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > limitBytes) return null
                digest.update(buf, 0, n)
            }
            Hashing.toHex(digest.digest())
        } catch (e: IOException) {
            null
        }
    }

    /** Resolves [relative] under [base] and refuses path traversal or absolute paths. */
    fun safeResolve(base: File, relative: String): File? {
        if (relative.isBlank() || relative.startsWith("/") || relative.contains('\\')) return null
        val parts = relative.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        val baseCanonical = base.canonicalFile
        val candidate = File(baseCanonical, relative).canonicalFile
        return if (candidate.path == baseCanonical.path || candidate.path.startsWith(baseCanonical.path + File.separator)) candidate else null
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var idx = -1
        while (value >= 1024.0 && idx < units.lastIndex) {
            value /= 1024.0
            idx++
        }
        return if (value >= 100) "${value.roundToInt()} ${units[idx]}" else String.format(java.util.Locale.US, "%.1f %s", value, units[idx])
    }

    fun copyStream(input: InputStream, output: OutputStream): Long {
        val buf = ByteArray(128 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            total += n
        }
        return total
    }
}
