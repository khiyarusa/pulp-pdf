package dev.pumpkinlabs.pulp.core.common.pdf

import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class MinimalPdfWriterTest {

    private fun jpeg(width: Int, height: Int, color: Color): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = color
        g.fillRect(0, 0, width, height)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "jpg", out)
        return out.toByteArray()
    }

    @Test
    fun generatedPdfLoadsInPdfBoxWithCorrectPagesAndMetadata() {
        val page1 = ImagePdfPage(jpeg(64, 96, Color(217, 107, 31)), 64, 96, 400f, 600f)
        val page2 = ImagePdfPage(jpeg(96, 64, Color(40, 90, 140)), 96, 64, 842f, 595f)
        val bytes = MinimalPdfWriter.writeImagePdf(listOf(page1, page2), title = "Pulp Test", author = "Pumpkin Labs")
        assertEquals("%PDF-1.4", String(bytes.copyOfRange(0, 8), Charsets.ISO_8859_1))
        Loader.loadPDF(bytes).use { doc: PDDocument ->
            assertEquals(2, doc.numberOfPages)
            assertEquals(400f, doc.getPage(0).mediaBox.width, 0.01f)
            assertEquals(600f, doc.getPage(0).mediaBox.height, 0.01f)
            assertEquals(842f, doc.getPage(1).mediaBox.width, 0.01f)
            assertEquals(595f, doc.getPage(1).mediaBox.height, 0.01f)
            assertEquals("Pulp Test", doc.documentInformation.title)
            assertEquals("Pumpkin Labs", doc.documentInformation.author)
            val resources = doc.getPage(0).resources
            val image = resources.getXObject(resources.xObjectNames.first()) as PDImageXObject
            assertEquals(64, image.width)
            assertEquals(96, image.height)
        }
    }

    @Test
    fun unicodeMetadataRoundTrips() {
        val bytes = MinimalPdfWriter.writeImagePdf(
            listOf(ImagePdfPage(jpeg(8, 8, Color.WHITE), 8, 8, 100f, 100f)),
            title = "جزوه فارسی — 日本語",
            author = "Pumpkin (Labs) \\ Test",
        )
        Loader.loadPDF(bytes).use { doc ->
            assertEquals("جزوه فارسی — 日本語", doc.documentInformation.title)
            assertEquals("Pumpkin (Labs) \\ Test", doc.documentInformation.author)
        }
    }

    @Test
    fun everyPageStartsWithPdfHeader() {
        val bytes = MinimalPdfWriter.writeImagePdf(listOf(ImagePdfPage(jpeg(8, 8, Color.BLACK), 8, 8, 100f, 100f)))
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.contains("/Count 1"))
        assertTrue(text.contains("startxref"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyDocumentIsRejected() {
        MinimalPdfWriter.writeImagePdf(emptyList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidImageDimensionsAreRejected() {
        MinimalPdfWriter.writeImagePdf(listOf(ImagePdfPage(jpeg(8, 8, Color.BLACK), 0, 8, 100f, 100f)))
    }
}
