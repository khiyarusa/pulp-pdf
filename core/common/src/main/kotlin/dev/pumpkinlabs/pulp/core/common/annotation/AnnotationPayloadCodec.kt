package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.BrushTexture
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.util.zip.CRC32

class AnnotationCodecException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Compact binary codec for annotation payloads. Layout:
 * [magic PLPA][version][payloadLength][payload][crc32(payload)].
 *
 * The decoder enforces hard limits on every length prefix because payload files and backup
 * packages are treated as untrusted input.
 */
object AnnotationPayloadCodec {
    private const val MAGIC = 0x504C5041 // "PLPA"
    private const val VERSION = 1
    private const val MAX_PAYLOAD = 48 * 1024 * 1024
    private const val MAX_POINTS = 600_000
    private const val MAX_RECTS = 20_000
    private const val MAX_STRING = 4 * 1024 * 1024
    private const val MAX_IMAGE = 24 * 1024 * 1024

    fun encode(annotation: Annotation): ByteArray {
        val payloadStream = ByteArrayOutputStream(256 + annotation.points.size * 24)
        DataOutputStream(payloadStream).use { out ->
            out.writeText(annotation.id)
            out.writeText(annotation.documentId)
            out.writeInt(annotation.pageIndex)
            out.writeInt(annotation.type.ordinal)
            val s = annotation.style
            out.writeLong(s.colorArgb)
            out.writeFloat(s.alpha)
            out.writeFloat(s.widthPt)
            out.writeInt(s.brush.ordinal)
            out.writeInt(s.texture.ordinal)
            out.writeFloat(s.smoothing)
            out.writeBoolean(s.pressureEnabled)
            out.writeBoolean(s.taper)
            out.writeFloat(s.fontSizePt)
            out.writeBoolean(s.fillColorArgb != null)
            if (s.fillColorArgb != null) out.writeLong(s.fillColorArgb)
            out.writeLong(s.seed)
            out.writeFloat(annotation.rotationDeg)
            out.writeInt(annotation.zIndex)
            out.writeNullableText(annotation.groupId)
            out.writeBoolean(annotation.locked)
            out.writeFloat(annotation.pageWidthPt)
            out.writeFloat(annotation.pageHeightPt)
            out.writeLong(annotation.createdAt)
            out.writeLong(annotation.updatedAt)
            out.writeInt(annotation.points.size)
            for (p in annotation.points) {
                out.writeFloat(p.x)
                out.writeFloat(p.y)
                out.writeFloat(p.pressure)
                out.writeFloat(p.tilt)
                out.writeLong(p.timestampMs)
            }
            out.writeInt(annotation.rects.size)
            for (r in annotation.rects) {
                out.writeFloat(r.left)
                out.writeFloat(r.top)
                out.writeFloat(r.right)
                out.writeFloat(r.bottom)
            }
            out.writeText(annotation.text)
            val image = annotation.imageBytes
            out.writeInt(image?.size ?: -1)
            if (image != null) out.write(image)
            out.writeText(annotation.imageMime)
        }
        val payload = payloadStream.toByteArray()
        if (payload.size > MAX_PAYLOAD) throw AnnotationCodecException("Annotation payload exceeds size limit")
        val crc = CRC32().apply { update(payload) }.value.toInt()
        val out = ByteArrayOutputStream(payload.size + 16)
        DataOutputStream(out).use { dos ->
            dos.writeInt(MAGIC)
            dos.writeInt(VERSION)
            dos.writeInt(payload.size)
            dos.write(payload)
            dos.writeInt(crc)
        }
        return out.toByteArray()
    }

    @Throws(AnnotationCodecException::class)
    fun decode(bytes: ByteArray): Annotation {
        try {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                if (input.readInt() != MAGIC) throw AnnotationCodecException("Not a Pulp annotation payload")
                val version = input.readInt()
                if (version != VERSION) throw AnnotationCodecException("Unsupported annotation payload version $version")
                val length = input.readInt()
                if (length < 0 || length > MAX_PAYLOAD || length > bytes.size - 16) {
                    throw AnnotationCodecException("Invalid annotation payload length")
                }
                val payload = ByteArray(length)
                input.readFully(payload)
                val expectedCrc = input.readInt()
                val actualCrc = CRC32().apply { update(payload) }.value.toInt()
                if (expectedCrc != actualCrc) throw AnnotationCodecException("Annotation payload checksum mismatch")
                if (input.read() != -1) throw AnnotationCodecException("Trailing bytes in annotation payload")

                DataInputStream(ByteArrayInputStream(payload)).use { p ->
                    val id = p.readText()
                    if (id.isBlank()) throw AnnotationCodecException("Annotation id is empty")
                    val documentId = p.readText()
                    val pageIndex = p.readInt()
                    if (pageIndex < 0) throw AnnotationCodecException("Negative page index")
                    val type = enumAt<AnnotationType>(p.readInt())
                    val style = AnnotationStyle(
                        colorArgb = p.readLong(),
                        alpha = p.readFloat(),
                        widthPt = p.readFloat(),
                        brush = enumAt<BrushKind>(p.readInt()),
                        texture = enumAt<BrushTexture>(p.readInt()),
                        smoothing = p.readFloat(),
                        pressureEnabled = p.readBoolean(),
                        taper = p.readBoolean(),
                        fontSizePt = p.readFloat(),
                        fillColorArgb = if (p.readBoolean()) p.readLong() else null,
                        seed = p.readLong(),
                    ).normalized()
                    val rotationDeg = p.readFloat()
                    val zIndex = p.readInt()
                    val groupId = p.readNullableText()
                    val locked = p.readBoolean()
                    val pageWidthPt = p.readFloat()
                    val pageHeightPt = p.readFloat()
                    if (!pageWidthPt.isFinite() || !pageHeightPt.isFinite() || pageWidthPt <= 0f || pageHeightPt <= 0f) {
                        throw AnnotationCodecException("Invalid page dimensions: $pageWidthPt x $pageHeightPt (id=$id rot=$rotationDeg z=$zIndex group=$groupId locked=$locked)")
                    }
                    val createdAt = p.readLong()
                    val updatedAt = p.readLong()
                    val pointCount = p.readInt()
                    if (pointCount < 0 || pointCount > MAX_POINTS) throw AnnotationCodecException("Invalid point count")
                    val points = ArrayList<StrokePoint>(pointCount)
                    repeat(pointCount) {
                        points.add(
                            StrokePoint(
                                x = p.readFloat(),
                                y = p.readFloat(),
                                pressure = p.readFloat().coerceIn(0f, 1f),
                                tilt = p.readFloat().coerceIn(-1f, 1f),
                                timestampMs = p.readLong(),
                            ),
                        )
                    }
                    val rectCount = p.readInt()
                    if (rectCount < 0 || rectCount > MAX_RECTS) throw AnnotationCodecException("Invalid rect count")
                    val rects = ArrayList<PageBox>(rectCount)
                    repeat(rectCount) {
                        rects.add(PageBox(p.readFloat(), p.readFloat(), p.readFloat(), p.readFloat()))
                    }
                    val text = p.readText()
                    val imageLength = p.readInt()
                    val image = when {
                        imageLength == -1 -> null
                        imageLength < 0 || imageLength > MAX_IMAGE -> throw AnnotationCodecException("Invalid image length")
                        else -> ByteArray(imageLength).also { p.readFully(it) }
                    }
                    val imageMime = p.readText()
                    if (p.read() != -1) throw AnnotationCodecException("Trailing bytes in annotation payload body")
                    return Annotation(
                        id = id,
                        documentId = documentId,
                        pageIndex = pageIndex,
                        type = type,
                        style = style,
                        points = points,
                        rects = rects,
                        text = text,
                        imageBytes = image,
                        imageMime = imageMime,
                        rotationDeg = AnnotationGeometry.normalizeDegrees(rotationDeg),
                        zIndex = zIndex,
                        groupId = groupId,
                        locked = locked,
                        pageWidthPt = pageWidthPt,
                        pageHeightPt = pageHeightPt,
                        createdAt = createdAt,
                        updatedAt = updatedAt,
                    )
                }
            }
        } catch (e: AnnotationCodecException) {
            throw e
        } catch (e: EOFException) {
            throw AnnotationCodecException("Truncated annotation payload", e)
        } catch (e: Exception) {
            throw AnnotationCodecException("Malformed annotation payload", e)
        }
    }

    private inline fun <reified T : Enum<T>> enumAt(index: Int): T {
        val values = enumValues<T>()
        if (index !in values.indices) throw AnnotationCodecException("Invalid enum index $index")
        return values[index]
    }

    private fun DataOutputStream.writeText(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_STRING) throw AnnotationCodecException("String exceeds payload limit")
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataOutputStream.writeNullableText(value: String?) {
        if (value == null) writeInt(-1) else writeText(value)
    }

    private fun DataInputStream.readText(): String {
        val len = readInt()
        if (len < 0 || len > MAX_STRING) throw AnnotationCodecException("Invalid string length")
        val bytes = ByteArray(len)
        readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun DataInputStream.readNullableText(): String? {
        val len = readInt()
        if (len == -1) return null
        if (len < 0 || len > MAX_STRING) throw AnnotationCodecException("Invalid string length")
        val bytes = ByteArray(len)
        readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }
}
