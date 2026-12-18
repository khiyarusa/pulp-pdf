package dev.pumpkinlabs.pulp.core.common.annotation

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Random

/** Deterministic mutation tests: decoders must reject arbitrary bytes without crashing or OOM. */
class DecoderRobustnessTest {
    @Test
    fun randomBytesNeverDecodeAndOnlyThrowTypedExceptions() {
        val random = Random(0x50554C50L)
        repeat(600) { iteration ->
            val size = random.nextInt(256)
            val bytes = ByteArray(size).also { random.nextBytes(it) }
            try {
                AnnotationPayloadCodec.decode(bytes)
                fail("Random payload decoded at iteration $iteration")
            } catch (expected: AnnotationCodecException) {
                assertNotNull(expected.message)
            }
            try {
                AnnotationDraftCodec.decode(bytes)
                fail("Random draft decoded at iteration $iteration")
            } catch (expected: DraftCodecException) {
                assertNotNull(expected.message)
            }
        }
    }

    @Test
    fun mutatedValidPayloadsAreRejectedByChecksumOrTypedError() {
        val random = Random(42)
        val source = AnnotationPayloadCodec.encode(
            dev.pumpkinlabs.pulp.core.common.model.Annotation(
                id = "robust", documentId = "doc", pageIndex = 0,
                type = dev.pumpkinlabs.pulp.core.common.model.AnnotationType.SPRAY,
                points = List(40) { dev.pumpkinlabs.pulp.core.common.model.StrokePoint(it * 1.5f, it * 2.5f, 0.5f) },
                rects = listOf(dev.pumpkinlabs.pulp.core.common.model.PageBox(1f, 2f, 3f, 4f)),
                text = "متن نمونه — test",
                imageBytes = ByteArray(64) { it.toByte() },
            ),
        )
        repeat(600) {
            val mutated = source.copyOf()
            val flips = 1 + random.nextInt(3)
            repeat(flips) {
                val idx = 4 + random.nextInt(mutated.size - 4)
                mutated[idx] = (mutated[idx].toInt() xor (1 shl random.nextInt(8))).toByte()
            }
            try {
                AnnotationPayloadCodec.decode(mutated)
                fail("Mutated payload unexpectedly decoded")
            } catch (expected: AnnotationCodecException) {
                assertTrue(expected.message!!.isNotBlank())
            }
        }
    }

    @Test
    fun encodedPayloadContainsMagicVersionLengthCrcStructure() {
        val bytes = AnnotationPayloadCodec.encode(
            dev.pumpkinlabs.pulp.core.common.model.Annotation(id = "x", documentId = "d", pageIndex = 0, type = dev.pumpkinlabs.pulp.core.common.model.AnnotationType.LINE),
        )
        assertTrue(bytes.size >= 28)
        val magic = String(bytes.copyOfRange(0, 4), Charsets.ISO_8859_1)
        assertTrue(magic == "PLPA")
        val declared = ((bytes[8].toInt() and 0xFF) shl 24) or ((bytes[9].toInt() and 0xFF) shl 16) or ((bytes[10].toInt() and 0xFF) shl 8) or (bytes[11].toInt() and 0xFF)
        assertTrue(declared == bytes.size - 16)
    }
}
