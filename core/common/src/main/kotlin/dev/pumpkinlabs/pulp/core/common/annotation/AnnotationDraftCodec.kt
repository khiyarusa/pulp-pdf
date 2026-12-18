package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.CRC32

data class AnnotationDraft(
    val documentId: String,
    val savedAt: Long,
    val annotations: List<Annotation>,
)

class DraftCodecException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Crash-recovery draft container: a checksummed bundle of annotation payloads. Drafts are written
 * while a document is being edited and deleted after a clean autosave/close; a leftover valid
 * draft on next open is restored instead of losing unsaved strokes.
 */
object AnnotationDraftCodec {
    private const val MAGIC = 0x504C4452 // "PLDR"
    private const val VERSION = 1
    private const val MAX_ANNOTATIONS = 50_000
    private const val MAX_DRAFT_BYTES = 96 * 1024 * 1024
    private const val MAX_ANNOTATION_BYTES = 48 * 1024 * 1024

    fun encode(draft: AnnotationDraft): ByteArray {
        val docBytes = draft.documentId.toByteArray(Charsets.UTF_8)
        if (docBytes.size > 4096) throw DraftCodecException("Document id is too long for a draft")
        if (draft.annotations.size > MAX_ANNOTATIONS) throw DraftCodecException("Too many annotations for a draft")
        val payloadOut = ByteArrayOutputStream()
        DataOutputStream(payloadOut).use { out ->
            out.writeInt(docBytes.size)
            out.write(docBytes)
            out.writeLong(draft.savedAt)
            out.writeInt(draft.annotations.size)
            for (a in draft.annotations) {
                val bytes = AnnotationPayloadCodec.encode(a)
                if (bytes.isEmpty() || bytes.size > MAX_ANNOTATION_BYTES) {
                    throw DraftCodecException("Annotation exceeds draft size limit")
                }
                out.writeInt(bytes.size)
                out.write(bytes)
                if (payloadOut.size() > MAX_DRAFT_BYTES) throw DraftCodecException("Draft exceeds size limit")
            }
        }
        val payload = payloadOut.toByteArray()
        if (payload.size > MAX_DRAFT_BYTES) throw DraftCodecException("Draft exceeds size limit")
        val crc = CRC32().apply { update(payload) }.value.toInt()
        return ByteArrayOutputStream(payload.size + 16).also { bos ->
            DataOutputStream(bos).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(VERSION)
                out.writeInt(payload.size)
                out.write(payload)
                out.writeInt(crc)
            }
        }.toByteArray()
    }

    fun decode(bytes: ByteArray): AnnotationDraft {
        try {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                if (input.readInt() != MAGIC) throw DraftCodecException("Not a Pulp draft file")
                val version = input.readInt()
                if (version != VERSION) throw DraftCodecException("Unsupported draft version $version")
                val length = input.readInt()
                if (length < 0 || length > MAX_DRAFT_BYTES || length > bytes.size - 16) throw DraftCodecException("Invalid draft length")
                val payload = ByteArray(length)
                input.readFully(payload)
                val expected = input.readInt()
                if (expected != CRC32().apply { update(payload) }.value.toInt()) throw DraftCodecException("Draft checksum mismatch")
                if (input.read() != -1) throw DraftCodecException("Trailing bytes in draft")
                DataInputStream(ByteArrayInputStream(payload)).use { p ->
                    val docLen = p.readInt()
                    if (docLen !in 0..4096) throw DraftCodecException("Invalid document id length")
                    val docBytes = ByteArray(docLen).also { p.readFully(it) }
                    val documentId = String(docBytes, Charsets.UTF_8)
                    val savedAt = p.readLong()
                    val count = p.readInt()
                    if (count < 0 || count > MAX_ANNOTATIONS) throw DraftCodecException("Invalid draft annotation count")
                    val list = ArrayList<Annotation>(count)
                    repeat(count) {
                        val len = p.readInt()
                        if (len <= 0 || len > 48 * 1024 * 1024) throw DraftCodecException("Invalid annotation length in draft")
                        val ab = ByteArray(len).also { p.readFully(it) }
                        val annotation = AnnotationPayloadCodec.decode(ab)
                        if (annotation.documentId != documentId) throw DraftCodecException("Draft contains an annotation for another document")
                        list.add(annotation)
                    }
                    if (p.read() != -1) throw DraftCodecException("Trailing bytes in draft payload")
                    return AnnotationDraft(documentId, savedAt, list)
                }
            }
        } catch (e: DraftCodecException) {
            throw e
        } catch (e: AnnotationCodecException) {
            throw DraftCodecException("Draft contains a malformed annotation", e)
        } catch (e: Exception) {
            throw DraftCodecException("Malformed draft file", e)
        }
    }
}
