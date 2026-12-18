package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AnnotationPayloadCodecTest {
    private fun ink(id: String = "a1"): Annotation = Annotation(
        id = id,
        documentId = "doc-1",
        pageIndex = 3,
        type = AnnotationType.INK,
        style = AnnotationStyle(
            colorArgb = 0xFFD96B1F, alpha = 0.8f, widthPt = 3.5f, brush = BrushKind.PENCIL,
            smoothing = 0.42f, pressureEnabled = true, taper = false, fontSizePt = 14f,
            fillColorArgb = 0x11223344, seed = 987654321L,
        ),
        points = listOf(
            StrokePoint(10f, 20f, 0.25f, -0.5f, 1000L),
            StrokePoint(11.5f, 22.25f, 0.75f, 0.5f, 1016L),
            StrokePoint(30f, 40f, 1f, 0f, 1033L),
        ),
        rotationDeg = 35f,
        zIndex = 7,
        groupId = "g1",
        locked = true,
        pageWidthPt = 595f,
        pageHeightPt = 842f,
        createdAt = 111L,
        updatedAt = 222L,
    )

    @Test
    fun roundTripInkIsLossless() {
        val original = ink()
        val decoded = AnnotationPayloadCodec.decode(AnnotationPayloadCodec.encode(original))
        assertEquals(original, decoded)
        assertArrayEquals(original.points.map { it.x }.toFloatArray(), decoded.points.map { it.x }.toFloatArray(), 0f)
    }

    @Test
    fun roundTripTextHighlightWithRectsAndUnicodeText() {
        val original = Annotation(
            id = "h1", documentId = "doc-1", pageIndex = 0, type = AnnotationType.HIGHLIGHT_TEXT,
            style = AnnotationStyle(colorArgb = 0xFFFFC107, alpha = 0.38f, brush = BrushKind.HIGHLIGHTER),
            rects = listOf(PageBox(10f, 20f, 110f, 34f), PageBox(12f, 38f, 90f, 51f)),
            text = "سلام دنیا — Hello, world! 日本語 한국어",
            zIndex = 2, createdAt = 1L, updatedAt = 2L,
        )
        val decoded = AnnotationPayloadCodec.decode(AnnotationPayloadCodec.encode(original))
        assertEquals(original, decoded)
        assertEquals(2, decoded.rects.size)
    }

    @Test
    fun roundTripImageBytes() {
        val bytes = ByteArray(512) { (it * 31).toByte() }
        val original = Annotation(
            id = "img", documentId = "d", pageIndex = 1, type = AnnotationType.SIGNATURE,
            points = listOf(StrokePoint(20f, 30f), StrokePoint(140f, 80f)),
            imageBytes = bytes, imageMime = "image/png", text = "signature",
        )
        val decoded = AnnotationPayloadCodec.decode(AnnotationPayloadCodec.encode(original))
        assertArrayEquals(bytes, decoded.imageBytes)
        assertEquals("image/png", decoded.imageMime)
        assertEquals(original.copy(rotationDeg = 0f), decoded)
    }

    @Test
    fun checksumMismatchIsRejected() {
        val encoded = AnnotationPayloadCodec.encode(ink())
        encoded[20] = (encoded[20].toInt() xor 0x01).toByte()
        assertCodecFailure(encoded)
    }

    @Test
    fun truncatedPayloadIsRejected() {
        val encoded = AnnotationPayloadCodec.encode(ink())
        assertCodecFailure(encoded.copyOf(encoded.size - 5))
        assertCodecFailure(ByteArray(0))
    }

    @Test
    fun trailingBytesAreRejected() {
        val encoded = AnnotationPayloadCodec.encode(ink())
        assertCodecFailure(encoded + byteArrayOf(0))
    }

    @Test
    fun forgedHeaderWithHugeLengthIsRejectedWithoutAllocation() {
        val header = byteArrayOf(0x50, 0x4C, 0x50, 0x41, 0, 0, 0, 1, 0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0, 0, 0, 0)
        assertCodecFailure(header)
    }

    @Test
    fun randomGarbageIsRejected() {
        assertCodecFailure(ByteArray(64) { (it * 7 + 3).toByte() })
    }

    @Test
    fun emptyPointsAndNullGroupRoundTrip() {
        val a = ink().copy(points = emptyList(), groupId = null, locked = false, rotationDeg = 0f)
        val decoded = AnnotationPayloadCodec.decode(AnnotationPayloadCodec.encode(a))
        assertNull(decoded.groupId)
        assertTrue(decoded.points.isEmpty())
    }

    private fun assertCodecFailure(bytes: ByteArray) {
        try {
            AnnotationPayloadCodec.decode(bytes)
            fail("Expected AnnotationCodecException")
        } catch (expected: AnnotationCodecException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }
}
