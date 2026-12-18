package dev.pumpkinlabs.pulp.core.common.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

val PulpJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = false
    prettyPrint = false
}

object Hashing {
    fun sha256Hex(bytes: ByteArray): String = toHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append("%02x".format(b.toInt() and 0xFF))
        return sb.toString()
    }

    fun isHexSha256(value: String): Boolean = value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
}

@Serializable
data class BackupEntryInfo(
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
)

@Serializable
enum class BackupKind { MANUAL, INTERNAL_RECOVERY, SCHEDULED }

@Serializable
data class BackupManifest(
    val formatVersion: Int = 1,
    val appVersion: String,
    val createdAtEpochMs: Long,
    val databaseSchemaVersion: Int,
    val kind: BackupKind = BackupKind.MANUAL,
    val encrypted: Boolean = false,
    val includesDocuments: Boolean = false,
    val documentCount: Int = 0,
    val annotationCount: Int = 0,
    val noteCount: Int = 0,
    val flashcardCount: Int = 0,
    val bookmarkCount: Int = 0,
    val entries: List<BackupEntryInfo> = emptyList(),
    val note: String = "",
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
        const val MANIFEST_PATH = "manifest.json"
    }
}

@Serializable
data class BackupPreview(
    val manifest: BackupManifest,
    val verificationErrors: List<String> = emptyList(),
    val compatible: Boolean = true,
) {
    val valid: Boolean get() = verificationErrors.isEmpty() && compatible
}

@Serializable
data class RestoreSelection(
    val documents: Boolean = true,
    val annotations: Boolean = true,
    val study: Boolean = true,
    val collections: Boolean = true,
    val settings: Boolean = true,
    val includeDocumentFiles: Boolean = false,
)

object BackupVerifier {
    fun verify(manifest: BackupManifest, readEntry: (String) -> ByteArray?): List<String> {
        val errors = mutableListOf<String>()
        if (manifest.formatVersion != BackupManifest.CURRENT_FORMAT_VERSION) {
            errors.add("Unsupported backup format version ${manifest.formatVersion}")
        }
        if (manifest.entries.isEmpty()) errors.add("Backup contains no entries")
        val seen = mutableSetOf<String>()
        for (entry in manifest.entries) {
            if (!seen.add(entry.path)) errors.add("Duplicate entry ${entry.path}")
            if (entry.path.startsWith("/") || entry.path.contains("..") || entry.path.contains('\\')) {
                errors.add("Unsafe entry path ${entry.path}")
                continue
            }
            if (!Hashing.isHexSha256(entry.sha256)) {
                errors.add("Invalid checksum format for ${entry.path}")
                continue
            }
            val bytes = readEntry(entry.path)
            if (bytes == null) {
                errors.add("Missing entry ${entry.path}")
                continue
            }
            if (bytes.size.toLong() != entry.sizeBytes) {
                errors.add("Size mismatch for ${entry.path}")
            }
            if (Hashing.sha256Hex(bytes) != entry.sha256) {
                errors.add("Checksum mismatch for ${entry.path}")
            }
        }
        return errors
    }
}

class BackupCryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Passphrase-based encryption for backup packages using PBKDF2-HMAC-SHA256 and AES-256-GCM.
 * The header is authenticated as additional data, so version/iteration/salt/IV tampering is
 * detected before any plaintext is returned.
 */
object BackupCrypto {
    private const val MAGIC = 0x504C5042 // "PLPB"
    private const val VERSION = 1
    const val DEFAULT_ITERATIONS = 210_000
    const val MIN_PASSPHRASE_LENGTH = 8
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun isEncrypted(bytes: ByteArray): Boolean =
        bytes.size >= 8 && readInt(bytes, 0) == MAGIC

    fun encrypt(
        plaintext: ByteArray,
        passphrase: CharArray,
        iterations: Int = DEFAULT_ITERATIONS,
        salt: ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) },
        iv: ByteArray = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) },
    ): ByteArray {
        if (passphrase.size < MIN_PASSPHRASE_LENGTH) {
            throw BackupCryptoException("Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters")
        }
        if (salt.size < 8 || iv.size != IV_BYTES) throw BackupCryptoException("Invalid salt or IV length")
        if (iterations < 10_000) throw BackupCryptoException("Iteration count is too low")
        val header = ByteArrayOutputStream().also { bos ->
            DataOutputStream(bos).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(VERSION)
                out.writeInt(iterations)
                out.writeInt(salt.size)
                out.write(salt)
                out.writeInt(iv.size)
                out.write(iv)
            }
        }.toByteArray()
        return try {
            val key = deriveKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            val ciphertext = cipher.doFinal(plaintext)
            header + ciphertext
        } catch (e: Exception) {
            throw BackupCryptoException("Unable to encrypt backup", e)
        } finally {
            passphrase.fill('\u0000')
        }
    }

    fun decrypt(packageBytes: ByteArray, passphrase: CharArray): ByteArray {
        try {
            DataInputStream(packageBytes.inputStream()).use { input ->
                if (input.readInt() != MAGIC) throw BackupCryptoException("Not an encrypted Pulp backup")
                val version = input.readInt()
                if (version != VERSION) throw BackupCryptoException("Unsupported encrypted backup version $version")
                val iterations = input.readInt()
                if (iterations !in 10_000..5_000_000) throw BackupCryptoException("Unreasonable KDF iteration count")
                val saltLen = input.readInt()
                if (saltLen !in 8..64) throw BackupCryptoException("Invalid salt length")
                val salt = ByteArray(saltLen).also { input.readFully(it) }
                val ivLen = input.readInt()
                if (ivLen != IV_BYTES) throw BackupCryptoException("Invalid IV length")
                val iv = ByteArray(ivLen).also { input.readFully(it) }
                val headerLen = 4 + 4 + 4 + 4 + saltLen + 4 + ivLen
                val header = packageBytes.copyOfRange(0, headerLen)
                val ciphertext = packageBytes.copyOfRange(headerLen, packageBytes.size)
                if (ciphertext.size < TAG_BITS / 8) throw BackupCryptoException("Encrypted backup is truncated")
                val key = deriveKey(passphrase, salt, iterations)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
                cipher.updateAAD(header)
                return cipher.doFinal(ciphertext)
            }
        } catch (e: BackupCryptoException) {
            throw e
        } catch (e: Exception) {
            // Bad padding / authentication failures all mean the passphrase is wrong or data is damaged.
            throw BackupCryptoException("Wrong passphrase or damaged backup", e)
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /**
     * Streaming variant used for large backup packages. The output stream is closed and the GCM
     * authentication tag is written when this function returns.
     */
    fun encryptStreaming(
        plaintext: InputStream,
        output: OutputStream,
        passphrase: CharArray,
        iterations: Int = DEFAULT_ITERATIONS,
    ) {
        if (passphrase.size < MIN_PASSPHRASE_LENGTH) {
            passphrase.fill('\u0000')
            throw BackupCryptoException("Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters")
        }
        if (iterations !in 10_000..5_000_000) {
            passphrase.fill('\u0000')
            throw BackupCryptoException("Unreasonable KDF iteration count")
        }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val header = headerBytes(iterations, salt, iv)
        try {
            val key = deriveKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            output.write(header)
            CipherOutputStream(output, cipher).use { cipherOut ->
                plaintext.copyTo(cipherOut, 64 * 1024)
            }
        } catch (e: Exception) {
            throw BackupCryptoException("Unable to encrypt backup", e)
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /** Streaming decryption; writes unauthenticated bytes to [output] only for the caller to discard on failure. */
    fun decryptStreaming(input: InputStream, output: OutputStream, passphrase: CharArray) {
        try {
            val data = DataInputStream(input)
            val magic = data.readInt()
            if (magic != MAGIC) throw BackupCryptoException("Not an encrypted Pulp backup")
            val version = data.readInt()
            if (version != VERSION) throw BackupCryptoException("Unsupported encrypted backup version $version")
            val iterations = data.readInt()
            if (iterations !in 10_000..5_000_000) throw BackupCryptoException("Unreasonable KDF iteration count")
            val saltLen = data.readInt()
            if (saltLen !in 8..64) throw BackupCryptoException("Invalid salt length")
            val salt = ByteArray(saltLen).also { data.readFully(it) }
            val ivLen = data.readInt()
            if (ivLen != IV_BYTES) throw BackupCryptoException("Invalid IV length")
            val iv = ByteArray(ivLen).also { data.readFully(it) }
            val header = headerBytes(iterations, salt, iv)
            val key = deriveKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            val cipherInput = CipherInputStream(data, cipher)
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = cipherInput.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n)
            }
            output.flush()
        } catch (e: BackupCryptoException) {
            throw e
        } catch (e: Exception) {
            throw BackupCryptoException("Wrong passphrase or damaged backup", e)
        } finally {
            passphrase.fill('\u0000')
        }
    }

    private fun headerBytes(iterations: Int, salt: ByteArray, iv: ByteArray): ByteArray =
        ByteArrayOutputStream().also { bos ->
            DataOutputStream(bos).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(VERSION)
                out.writeInt(iterations)
                out.writeInt(salt.size)
                out.write(salt)
                out.writeInt(iv.size)
                out.write(iv)
            }
        }.toByteArray()

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
}

/** Entry paths used inside Pulp backup archives. */
object BackupPaths {
    const val DOCUMENTS_JSON = "data/documents.json"
    const val COLLECTIONS_JSON = "data/collections.json"
    const val ANNOTATIONS_JSON = "data/annotations.json"
    const val STUDY_JSON = "data/study.json"
    const val SETTINGS_JSON = "data/settings.json"
    const val ANNOTATION_FILES = "annotations/"
    const val DOCUMENT_FILES = "documents/"
    const val OCR_JSON = "data/ocr.json"
    const val COVER_FILES = "covers/"
}

fun BackupManifest.toJson(): String = PulpJson.encodeToString(this)
fun parseBackupManifest(json: String): BackupManifest = PulpJson.decodeFromString(json)
