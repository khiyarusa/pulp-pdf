package dev.pumpkinlabs.pulp.core.common.backup

import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraft
import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationDraftCodec
import dev.pumpkinlabs.pulp.core.common.annotation.DraftCodecException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupFormatTest {
    private val plain = "Pulp backup payload — آزمون پشتیبان‌گیری 日本語".toByteArray()

    @Test
    fun encryptionRoundTripAndRandomness() {
        val pass = "correct horse battery staple".toCharArray()
        val e1 = BackupCrypto.encrypt(plain, pass.copyOf(), iterations = 12_000)
        val e2 = BackupCrypto.encrypt(plain, pass.copyOf(), iterations = 12_000)
        assertTrue(BackupCrypto.isEncrypted(e1))
        assertFalse("Salt and IV must be random for every encryption", e1.contentEquals(e2))
        assertArrayEquals(plain, BackupCrypto.decrypt(e1, pass.copyOf()))
        assertArrayEquals(plain, BackupCrypto.decrypt(e2, pass.copyOf()))
    }

    @Test
    fun wrongPassphraseFailsCleanly() {
        val encrypted = BackupCrypto.encrypt(plain, "passphrase-one".toCharArray(), iterations = 10_000)
        try {
            BackupCrypto.decrypt(encrypted, "passphrase-two".toCharArray())
            fail("Expected failure")
        } catch (e: BackupCryptoException) {
            assertTrue(e.message!!.contains("Wrong passphrase"))
        }
    }

    @Test
    fun tamperedCiphertextAndHeaderAreRejected() {
        val pass = "a-strong-passphrase".toCharArray()
        val encrypted = BackupCrypto.encrypt(plain, pass.copyOf(), iterations = 10_000)
        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0x01).toByte()
        assertDecryptFails(tampered, pass)
        val headerTampered = encrypted.copyOf()
        headerTampered[11] = (headerTampered[11].toInt() xor 0x01).toByte() // iterations field
        assertDecryptFails(headerTampered, pass)
        assertDecryptFails(encrypted.copyOf(encrypted.size - 4), pass)
    }

    @Test
    fun shortPassphraseAndWeakIterationsAreRejected() {
        try {
            BackupCrypto.encrypt(plain, "short".toCharArray())
            fail("Expected failure")
        } catch (e: BackupCryptoException) {
            assertTrue(e.message!!.contains("at least"))
        }
        try {
            BackupCrypto.encrypt(plain, "long-enough-passphrase".toCharArray(), iterations = 1000)
            fail("Expected failure")
        } catch (e: BackupCryptoException) {
            assertTrue(e.message!!.contains("too low"))
        }
    }

    @Test
    fun streamingEncryptionRoundTripsLargePayloadAndRejectsTampering() {
        val data = ByteArray(300_000) { (it * 13 + 7).toByte() }
        val pass = "streaming-passphrase".toCharArray()
        val out = java.io.ByteArrayOutputStream()
        BackupCrypto.encryptStreaming(data.inputStream(), out, pass.copyOf(), iterations = 10_000)
        val encrypted = out.toByteArray()
        assertTrue(BackupCrypto.isEncrypted(encrypted))
        val decrypted = java.io.ByteArrayOutputStream()
        BackupCrypto.decryptStreaming(encrypted.inputStream(), decrypted, pass.copyOf())
        assertArrayEquals(data, decrypted.toByteArray())

        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex - 2] = (tampered[tampered.lastIndex - 2].toInt() xor 0x40).toByte()
        try {
            BackupCrypto.decryptStreaming(tampered.inputStream(), java.io.ByteArrayOutputStream(), pass.copyOf())
            fail("Expected tamper detection")
        } catch (expected: BackupCryptoException) {
            assertNotNull(expected.message)
        }
    }

    @Test
    fun draftCodecRoundTripsAndDetectsCorruption() {
        val a = dev.pumpkinlabs.pulp.core.common.model.Annotation(
            id = "a1", documentId = "doc", pageIndex = 2, type = dev.pumpkinlabs.pulp.core.common.model.AnnotationType.INK,
            points = listOf(
                dev.pumpkinlabs.pulp.core.common.model.StrokePoint(1f, 2f, 0.5f),
                dev.pumpkinlabs.pulp.core.common.model.StrokePoint(3f, 4f, 0.9f),
            ),
        )
        val draft = AnnotationDraft("doc", 123456789L, listOf(a))
        val bytes = AnnotationDraftCodec.encode(draft)
        val decoded = AnnotationDraftCodec.decode(bytes)
        assertEquals("doc", decoded.documentId)
        assertEquals(123456789L, decoded.savedAt)
        assertEquals(listOf(a), decoded.annotations)
        val corrupt = bytes.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }
        try {
            AnnotationDraftCodec.decode(corrupt)
            fail("Expected checksum failure")
        } catch (expected: DraftCodecException) {
            assertTrue(expected.message!!.contains("checksum", ignoreCase = true) || expected.message!!.contains("Malformed"))
        }
    }

    @Test
    fun decryptRejectsNonBackupData() {
        try {
            BackupCrypto.decrypt(ByteArray(64), "long-enough-pass".toCharArray())
            fail("Expected failure")
        } catch (e: BackupCryptoException) {
            assertTrue(e.message!!.contains("Not an encrypted"))
        }
    }

    @Test
    fun manifestJsonRoundTripPreservesFields() {
        val manifest = BackupManifest(
            appVersion = "0.1.0", createdAtEpochMs = 1_700_000_000_000L, databaseSchemaVersion = 1,
            includesDocuments = true, documentCount = 3, annotationCount = 42, noteCount = 5,
            flashcardCount = 9, bookmarkCount = 2, encrypted = true,
            entries = listOf(BackupEntryInfo("data/documents.json", 123, Hashing.sha256Hex("abc"))),
        )
        val parsed = parseBackupManifest(manifest.toJson())
        assertEquals(manifest, parsed)
    }

    @Test
    fun verifierAcceptsValidEntriesAndReportsSpecificFailures() {
        val entries = mapOf(
            "data/a.json" to "alpha".toByteArray(),
            "data/b.json" to "beta".toByteArray(),
        )
        val manifest = BackupManifest(
            appVersion = "t", createdAtEpochMs = 1, databaseSchemaVersion = 1,
            entries = entries.map { (p, b) -> BackupEntryInfo(p, b.size.toLong(), Hashing.sha256Hex(b)) },
        )
        assertTrue(BackupVerifier.verify(manifest, entries::get).isEmpty())

        val missing = BackupVerifier.verify(manifest) { null }
        assertEquals(2, missing.count { it.startsWith("Missing entry") })

        val corrupt = BackupVerifier.verify(manifest) { p -> if (p == "data/a.json") "alphX".toByteArray() else entries[p] }
        assertTrue(corrupt.any { it.contains("Checksum mismatch for data/a.json") })

        val size = BackupVerifier.verify(manifest) { p -> if (p == "data/b.json") "beta!".toByteArray() else entries[p] }
        assertTrue(size.any { it.contains("Size mismatch for data/b.json") })

        val unsafe = manifest.copy(entries = manifest.entries + BackupEntryInfo("../escape", 1, Hashing.sha256Hex("x")))
        val unsafeErrors = BackupVerifier.verify(unsafe, entries::get)
        assertTrue(unsafeErrors.any { it.contains("Unsafe entry path") })

        val wrongVersion = manifest.copy(formatVersion = 99)
        assertTrue(BackupVerifier.verify(wrongVersion, entries::get).any { it.contains("Unsupported backup format") })
    }

    @Test
    fun hashingIsStableAndValidated() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Hashing.sha256Hex("abc"))
        assertTrue(Hashing.isHexSha256(Hashing.sha256Hex("hello")))
        assertFalse(Hashing.isHexSha256("not-a-hash"))
        assertFalse(Hashing.isHexSha256("Z".repeat(64)))
        assertNotNull(BackupPreview(BackupManifest(appVersion = "x", createdAtEpochMs = 0, databaseSchemaVersion = 1)))
    }

    private fun assertDecryptFails(bytes: ByteArray, pass: CharArray) {
        try {
            BackupCrypto.decrypt(bytes, pass)
            fail("Expected BackupCryptoException")
        } catch (expected: BackupCryptoException) {
            assertNotNull(expected.message)
        }
    }
}
