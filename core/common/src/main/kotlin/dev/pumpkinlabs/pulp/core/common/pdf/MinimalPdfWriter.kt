package dev.pumpkinlabs.pulp.core.common.pdf

import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** One raster page for [MinimalPdfWriter]. [jpegBytes] must contain a baseline RGB JPEG. */
data class ImagePdfPage(
    val jpegBytes: ByteArray,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val widthPt: Float,
    val heightPt: Float,
)

/**
 * Small, dependency-free PDF 1.4 writer for image-only PDFs (image import, rasterized
 * compression, and irreversible rasterized redaction). It writes a conventional cross-reference
 * table and is intentionally limited to features that can be verified by unit tests.
 */
object MinimalPdfWriter {

    fun writeImagePdf(
        pages: List<ImagePdfPage>,
        title: String = "",
        author: String = "",
        creator: String = "Pulp",
    ): ByteArray {
        require(pages.isNotEmpty()) { "A PDF needs at least one page" }
        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun beginObject(number: Int) {
            while (offsets.size < number) offsets.add(0)
            offsets[number - 1] = out.size()
            writeAscii("$number 0 obj\n")
        }
        fun endObject() = writeAscii("endobj\n")

        writeAscii("%PDF-1.4\n")
        out.write(byteArrayOf(0x25, 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), 0x0A))

        val n = pages.size
        val infoNumber = 3 + n * 3
        val totalObjects = infoNumber

        // 1: Catalog
        beginObject(1)
        writeAscii("<< /Type /Catalog /Pages 2 0 R >>\n")
        endObject()

        // 2: Pages
        beginObject(2)
        val kids = (0 until n).joinToString(" ") { "${5 + it * 3} 0 R" }
        writeAscii("<< /Type /Pages /Kids [ $kids ] /Count $n >>\n")
        endObject()

        for ((i, page) in pages.withIndex()) {
            require(page.pixelWidth > 0 && page.pixelHeight > 0) { "Invalid image dimensions" }
            require(page.widthPt > 0f && page.heightPt > 0f) { "Invalid page dimensions" }
            val imageObj = 3 + i * 3
            val contentObj = imageObj + 1
            val pageObj = imageObj + 2

            beginObject(imageObj)
            writeAscii(
                "<< /Type /XObject /Subtype /Image /Width ${page.pixelWidth} /Height ${page.pixelHeight} " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode " +
                    "/Length ${page.jpegBytes.size} >>\nstream\n",
            )
            out.write(page.jpegBytes)
            writeAscii("\nendstream\n")
            endObject()

            val content = "q\n${fmt(page.widthPt)} 0 0 ${fmt(page.heightPt)} 0 0 cm\n/Im$i Do\nQ\n"
            val contentBytes = content.toByteArray(Charsets.ISO_8859_1)
            beginObject(contentObj)
            writeAscii("<< /Length ${contentBytes.size} >>\nstream\n")
            out.write(contentBytes)
            writeAscii("endstream\n")
            endObject()

            beginObject(pageObj)
            writeAscii(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${fmt(page.widthPt)} ${fmt(page.heightPt)}] " +
                    "/Resources << /ProcSet [/PDF /ImageC] /XObject << /Im$i $imageObj 0 R >> >> " +
                    "/Contents $contentObj 0 R >>\n",
            )
            endObject()
        }

        beginObject(infoNumber)
        writeAscii(
            "<< /Producer ${pdfString("Pulp PDF writer")} /Creator ${pdfString(creator)} " +
                "/Title ${pdfString(title)} /Author ${pdfString(author)} >>\n",
        )
        endObject()

        val xrefOffset = out.size()
        writeAscii("xref\n0 ${totalObjects + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (i in 1..totalObjects) {
            writeAscii("%010d 00000 n \n".format(offsets[i - 1]))
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(out.toByteArray()).copyOf(16)
        val id = digest.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
        writeAscii("trailer\n<< /Size ${totalObjects + 1} /Root 1 0 R /Info $infoNumber 0 R /ID [<$id> <$id>] >>\n")
        writeAscii("startxref\n$xrefOffset\n%%EOF\n")
        return out.toByteArray()
    }

    private fun fmt(v: Float): String {
        val rounded = Math.round(v * 1000.0) / 1000.0
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
    }

    private fun pdfString(value: String): String {
        // PDF text strings can be PDFDocEncoding or UTF-16BE with a byte-order mark (FE FF).
        // Emit a literal string with octal escapes; PDFBox and all mainstream readers decode it.
        val ascii = value.all { it.code in 32..126 }
        if (ascii) {
            return buildString {
                append('(')
                for (c in value) {
                    when (c) {
                        '(', ')', '\\' -> append('\\').append(c)
                        else -> append(c)
                    }
                }
                append(')')
            }
        }
        val bytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + value.toByteArray(Charsets.UTF_16BE)
        return buildString {
            append('(')
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                if (v in 32..126 && v != '('.code && v != ')'.code && v != '\\'.code) {
                    append(v.toChar())
                } else {
                    append('\\')
                    append(((v shr 6) and 7).toString())
                    append(((v shr 3) and 7).toString())
                    append((v and 7).toString())
                }
            }
            append(')')
        }
    }
}
