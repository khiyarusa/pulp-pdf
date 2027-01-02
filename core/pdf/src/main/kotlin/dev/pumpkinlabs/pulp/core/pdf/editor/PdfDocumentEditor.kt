package dev.pumpkinlabs.pulp.core.pdf.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDComboBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDListBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import dev.pumpkinlabs.pulp.core.common.export.BlankPageSource
import dev.pumpkinlabs.pulp.core.common.export.ExportKind
import dev.pumpkinlabs.pulp.core.common.export.ExternalPdfPage
import dev.pumpkinlabs.pulp.core.common.export.FlattenExportOptions
import dev.pumpkinlabs.pulp.core.common.export.ImagePageSource
import dev.pumpkinlabs.pulp.core.common.export.NormalizedRect
import dev.pumpkinlabs.pulp.core.common.export.OriginalPage
import dev.pumpkinlabs.pulp.core.common.export.PagePlan
import dev.pumpkinlabs.pulp.core.common.export.PageSource
import dev.pumpkinlabs.pulp.core.common.export.PageTransformMath
import dev.pumpkinlabs.pulp.core.common.export.PdfMetadataEdit
import dev.pumpkinlabs.pulp.core.common.export.TextOverlaySpec
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.FormFieldInfo
import dev.pumpkinlabs.pulp.core.common.model.FormFieldKind
import dev.pumpkinlabs.pulp.core.common.model.OcrPageText
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import dev.pumpkinlabs.pulp.core.pdf.graphics.AnnotationCanvasRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.IdentityHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ExportOutcome(
    val kind: ExportKind,
    val pageCount: Int,
    val annotatedPages: Int = 0,
    val warnings: List<String> = emptyList(),
    val byteCount: Long = -1L,
)

data class FormInspection(
    val fields: List<FormFieldInfo>,
    val hasSignatures: Boolean,
    val hasForms: Boolean,
)

data class FormFillResult(
    val filledFields: Int,
    val errors: List<String>,
    val flattened: Boolean,
)

/**
 * PDFBox-Android backed structural editor and exporter. All methods operate on copies and write
 * a new PDF to the caller's stream; source documents are never modified.
 */
class PdfDocumentEditor(private val appContext: Context) {

    // ---------------------------------------------------------------------------------------
    // Page plan rewriting
    // ---------------------------------------------------------------------------------------

    suspend fun rewritePages(
        plan: PagePlan,
        password: String? = null,
        metadata: PdfMetadataEdit? = null,
        decorations: List<TextOverlaySpec> = emptyList(),
        encryption: PdfEncryptionSpec? = null,
        to: OutputStream,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        if (plan.pages.isEmpty()) throw PdfEditException("The output document needs at least one page")
        if (plan.pages.size > MAX_OUTPUT_PAGES) throw PdfEditException("The output document exceeds $MAX_OUTPUT_PAGES pages")
        PdfBoxRuntime.init(appContext)
        val out = PDDocument()
        val openDocs = HashMap<String, PDDocument>()
        val warnings = mutableListOf<String>()
        var signaturesFound = false
        try {
            fun open(location: String): PDDocument {
                return openDocs.getOrPut(location) {
                    PdfBoxRuntime.loadLocation(appContext, location, password).also { doc ->
                        if (hasSignatures(doc)) signaturesFound = true
                    }
                }
            }

            openDocs.getOrPut(plan.baseUri) { open(plan.baseUri) }.let { base ->
                if (base.documentInformation != null) copyInfo(base, out)
            }

            for (spec in plan.pages) {
                when (spec) {
                    is OriginalPage -> {
                        val src = open(plan.baseUri)
                        if (spec.sourcePage !in 0 until src.numberOfPages) throw PdfEditException("Page ${spec.sourcePage + 1} is not in the source document")
                        out.importPage(src.getPage(spec.sourcePage))
                    }
                    is ExternalPdfPage -> {
                        val src = open(spec.uri)
                        if (spec.pageIndex !in 0 until src.numberOfPages) throw PdfEditException("Page ${spec.pageIndex + 1} is not in the inserted document")
                        out.importPage(src.getPage(spec.pageIndex))
                    }
                    is ImagePageSource -> addImagePage(out, spec)
                    is BlankPageSource -> addBlankPage(out, spec)
                }
                val page = out.getPage(out.numberOfPages - 1)
                if (spec.rotationDelta != 0) {
                    page.rotation = normalizeRotation(page.rotation + spec.rotationDelta * 90)
                }
                val crop = spec.crop
                if (crop != null && spec !is BlankPageSource) {
                    applyCrop(page, crop)
                }
            }

            // Metadata: explicit edit wins; otherwise base document info was copied above.
            if (metadata != null) applyMetadataEdit(out, metadata)
            out.documentInformation.producer = "Pulp ${PULP_VERSION}"
            out.documentInformation.creator = out.documentInformation.creator?.takeIf { !it.isNullOrBlank() } ?: "Pulp"

            if (decorations.isNotEmpty()) {
                applyDecorations(out, decorations, out.documentInformation.title.orEmpty(), warnings)
            }
            if (signaturesFound) {
                warnings.add("The source contains digital signatures. Exporting an edited copy does not preserve their cryptographic validity.")
            }
            PdfBoxRuntime.save(out, to, encryption)
            ExportOutcome(ExportKind.FLATTENED_PDF, out.numberOfPages, warnings = warnings)
        } catch (e: PdfOpenException) {
            throw e
        } catch (e: PdfEditException) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw PdfEditException("Not enough memory to build the edited PDF", e)
        } catch (e: IOException) {
            throw PdfEditException("The edited PDF could not be written: ${e.message ?: "I/O error"}", e)
        } finally {
            runCatching { out.close() }
            openDocs.values.forEach { runCatching { it.close() } }
        }
    }

    private fun addBlankPage(doc: PDDocument, spec: BlankPageSource) {
        val w = spec.widthPt.coerceIn(36f, 20_000f)
        val h = spec.heightPt.coerceIn(36f, 20_000f)
        val page = PDPage(PDRectangle(0f, 0f, w, h))
        doc.addPage(page)
        val argb = spec.backgroundArgb.toInt()
        if (argb != Color.WHITE) {
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true, true).use { cs ->
                cs.setNonStrokingColor(Color.red(argb), Color.green(argb), Color.blue(argb))
                cs.addRect(0f, 0f, w, h)
                cs.fill()
            }
        }
    }

    private fun addImagePage(doc: PDDocument, spec: ImagePageSource) {
        val bitmap = decodeBitmapFromLocation(spec.uri, MAX_IMAGE_DIMENSION)
            ?: throw PdfEditException("An inserted image could not be decoded")
        try {
            val landscape = bitmap.width > bitmap.height
            val pageW = if (landscape) 841.89f else 595.28f
            val pageH = if (landscape) 595.28f else 841.89f
            val margin = 18f
            val availW = pageW - margin * 2f
            val availH = pageH - margin * 2f
            val scale = min(availW / bitmap.width, availH / bitmap.height)
            val drawW = bitmap.width * scale
            val drawH = bitmap.height * scale
            val dx = (pageW - drawW) / 2f
            val dy = (pageH - drawH) / 2f
            val page = PDPage(PDRectangle(0f, 0f, pageW, pageH))
            doc.addPage(page)
            val image = if (bitmap.hasAlpha()) LosslessFactory.createFromImage(doc, bitmap) else JPEGFactory.createFromImage(doc, bitmap, 0.9f)
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true, true).use { cs ->
                cs.setNonStrokingColor(255, 255, 255)
                cs.addRect(0f, 0f, pageW, pageH)
                cs.fill()
                cs.drawImage(image, dx, dy, drawW, drawH)
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun applyCrop(page: PDPage, crop: NormalizedRect) {
        val box = page.cropBox
        if (box.width <= 1f || box.height <= 1f) return
        val raw = PageTransformMath.croppedRawRect(
            rawWidth = box.width,
            rawHeight = box.height,
            rotationDegrees = page.rotation,
            lowerLeftX = box.lowerLeftX,
            lowerLeftY = box.lowerLeftY,
            crop = crop,
        )
        if (raw.width < 8f || raw.height < 8f) return
        page.cropBox = PDRectangle(raw.x, raw.y, raw.x + raw.width, raw.y + raw.height)
    }

    // ---------------------------------------------------------------------------------------
    // Decorations, metadata
    // ---------------------------------------------------------------------------------------

    private fun applyDecorations(doc: PDDocument, specs: List<TextOverlaySpec>, title: String, warnings: MutableList<String>) {
        val total = doc.numberOfPages
        for (i in 0 until total) {
            val page = doc.getPage(i)
            val (dispW, dispH) = displayedPageSize(page)
            val overlay = OverlayBitmapRenderer.render(i, total, dispW, dispH, specs, title) ?: continue
            try {
                embedUprightOverlay(doc, page, overlay)
            } finally {
                overlay.recycle()
            }
        }
    }

    fun displayedPageSize(page: PDPage): Pair<Float, Float> {
        val box = page.cropBox
        return PageTransformMath.displayedSize(box.width, box.height, page.rotation)
    }

    /**
     * Embeds an upright overlay bitmap (matching the page's displayed crop box) into the page's
     * content stream, transforming through /Rotate and crop-box offsets.
     */
    fun embedUprightOverlay(doc: PDDocument, page: PDPage, overlay: Bitmap) {
        val box = page.cropBox
        val m = PageTransformMath.uprightOverlayMatrix(box.width, box.height, page.rotation, box.lowerLeftX, box.lowerLeftY)
        val image = LosslessFactory.createFromImage(doc, overlay)
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            cs.transform(Matrix(m.a, m.b, m.c, m.d, m.e, m.f))
            cs.drawImage(image, 0f, 0f, 1f, 1f)
            cs.restoreGraphicsState()
        }
    }

    private fun applyMetadataEdit(doc: PDDocument, edit: PdfMetadataEdit) {
        val info = doc.documentInformation
        info.title = edit.title.take(500)
        info.author = edit.author.take(500)
        info.subject = edit.subject.take(1000)
        info.keywords = edit.keywords.take(1000)
    }

    private fun copyInfo(from: PDDocument, to: PDDocument) {
        val source = from.documentInformation
        val target = to.documentInformation
        target.title = source.title
        target.author = source.author
        target.subject = source.subject
        target.keywords = source.keywords
        target.creator = source.creator
        target.producer = source.producer
    }

    suspend fun updateMetadata(
        source: PdfSource,
        password: String? = null,
        edit: PdfMetadataEdit,
        encryption: PdfEncryptionSpec? = null,
        to: OutputStream,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        val doc = PdfBoxRuntime.load(appContext, source, password)
        try {
            applyMetadataEdit(doc, edit)
            doc.documentInformation.producer = "Pulp $PULP_VERSION"
            PdfBoxRuntime.save(doc, to, encryption)
            ExportOutcome(ExportKind.FLATTENED_PDF, doc.numberOfPages)
        } finally {
            runCatching { doc.close() }
        }
    }

    suspend fun encryptDocument(
        source: PdfSource,
        password: String? = null,
        encryption: PdfEncryptionSpec,
        to: OutputStream,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        val doc = PdfBoxRuntime.load(appContext, source, password)
        try {
            PdfBoxRuntime.save(doc, to, encryption)
            ExportOutcome(ExportKind.FLATTENED_PDF, doc.numberOfPages)
        } finally {
            runCatching { doc.close() }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Annotation flattening
    // ---------------------------------------------------------------------------------------

    suspend fun flattenAnnotations(
        source: PdfSource,
        password: String? = null,
        annotationsByPage: Map<Int, List<Annotation>>,
        options: FlattenExportOptions = FlattenExportOptions(),
        metadata: PdfMetadataEdit? = null,
        decorations: List<TextOverlaySpec> = emptyList(),
        encryption: PdfEncryptionSpec? = null,
        to: OutputStream,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        PdfBoxRuntime.init(appContext)
        val doc = PdfBoxRuntime.load(appContext, source, password)
        val renderer = AnnotationCanvasRenderer()
        val warnings = mutableListOf<String>()
        var annotatedPages = 0
        try {
            val range = resolvePageRange(doc.numberOfPages, options.pageStart, options.pageEnd)
            val scale = options.overlayScale.coerceIn(1f, 3f)
            if (options.includeAnnotations) {
                for (i in range) {
                    val anns = annotationsByPage[i].orEmpty().ifEmpty { continue }
                    val page = doc.getPage(i)
                    val (dispW, dispH) = displayedPageSize(page)
                    val overlay = renderer.renderPageBitmap(anns, dispW, dispH, scale)
                    if (overlay == null) {
                        warnings.add("Page ${i + 1} has too many or too large annotations to flatten at this resolution; increase available memory or export as a Pulp project.")
                        continue
                    }
                    try {
                        embedUprightOverlay(doc, page, overlay)
                        annotatedPages++
                    } finally {
                        overlay.recycle()
                    }
                }
            }
            if (decorations.isNotEmpty()) {
                applyDecorations(doc, decorations, metadata?.title ?: doc.documentInformation.title.orEmpty(), warnings)
            }
            if (metadata != null) applyMetadataEdit(doc, metadata)
            if (hasSignatures(doc)) {
                warnings.add("This document contains digital signatures. Flattening annotations creates a modified copy whose signatures are no longer cryptographically valid.")
            }
            PdfBoxRuntime.save(doc, to, encryption)
            ExportOutcome(ExportKind.FLATTENED_PDF, doc.numberOfPages, annotatedPages, warnings)
        } catch (e: OutOfMemoryError) {
            throw PdfEditException("Not enough memory to flatten annotations. Try exporting as a Pulp project instead.", e)
        } finally {
            renderer.clear()
            runCatching { doc.close() }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Extraction
    // ---------------------------------------------------------------------------------------

    suspend fun extractText(
        source: PdfSource,
        password: String? = null,
        ocrPages: Map<Int, OcrPageText> = emptyMap(),
        to: OutputStream,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        val doc = PdfBoxRuntime.load(appContext, source, password)
        var ocrUsed = 0
        try {
            val writer = OutputStreamWriter(BufferedOutputStream(to), Charsets.UTF_8)
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            for (i in 0 until doc.numberOfPages) {
                writer.write("\n\n===== Page ${i + 1} =====\n\n")
                val embedded = runCatching {
                    stripper.startPage = i + 1
                    stripper.endPage = i + 1
                    stripper.getText(doc).trim()
                }.getOrDefault("")
                val text = if (embedded.isBlank() && ocrPages[i] != null) {
                    ocrUsed++
                    ocrPages[i]!!.text
                } else embedded
                writer.write(text)
                writer.flush()
            }
            writer.flush()
            ExportOutcome(ExportKind.TEXT, doc.numberOfPages, ocrUsed)
        } finally {
            runCatching { doc.close() }
        }
    }

    suspend fun extractImages(
        source: PdfSource,
        password: String? = null,
        to: OutputStream,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        val doc = PdfBoxRuntime.load(appContext, source, password)
        val zip = ZipOutputStream(BufferedOutputStream(to))
        val seen = IdentityHashMap<Any, Boolean>()
        var count = 0
        try {
            outer@ for (i in 0 until doc.numberOfPages) {
                val page = doc.getPage(i)
                val resources = page.resources ?: continue
                for (name in resources.xObjectNames) {
                    if (count >= MAX_EXTRACTED_IMAGES) break@outer
                    val xobj = runCatching { resources.getXObject(name) }.getOrNull() ?: continue
                    if (xobj is PDImageXObject) {
                        val key = xobj.cosObject
                        if (seen.put(key, true) != null) continue
                        val bitmap = runCatching { xobj.image }.getOrNull() ?: continue
                        if (bitmap.width < 8 || bitmap.height < 8) {
                            bitmap.recycle()
                            continue
                        }
                        count++
                        val png = bitmap.hasAlpha()
                        val entryName = "page-${"%03d".format(i + 1)}-image-${"%02d".format(count)}.${if (png) "png" else "jpg"}"
                        zip.putNextEntry(ZipEntry(entryName))
                        val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                        bitmap.compress(format, 92, zip)
                        zip.closeEntry()
                        bitmap.recycle()
                    }
                }
            }
            zip.finish()
            ExportOutcome(ExportKind.IMAGES_ZIP, doc.numberOfPages, count)
        } finally {
            runCatching { zip.close() }
            runCatching { doc.close() }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Forms and signatures
    // ---------------------------------------------------------------------------------------

    suspend fun inspectForms(source: PdfSource, password: String? = null): FormInspection = withContext(Dispatchers.IO) {
        val doc = PdfBoxRuntime.load(appContext, source, password)
        try {
            val form = doc.documentCatalog.acroForm
            if (form == null) {
                FormInspection(emptyList(), hasSignatures(doc), false)
            } else {
                val widgetPages = IdentityHashMap<Any, Int>()
                for (i in 0 until doc.numberOfPages) {
                    val page = doc.getPage(i)
                    for (ann in runCatching { page.annotations }.getOrDefault(emptyList())) {
                        if (ann is PDAnnotationWidget) widgetPages[ann.cosObject] = i
                    }
                }
                val fields = ArrayList<FormFieldInfo>()
                for (field in form.fieldTree) {
                    if (fields.size >= MAX_FORM_FIELDS) break
                    val name = field.fullyQualifiedName ?: field.partialName ?: continue
                    val pageIndex = field.widgets.firstNotNullOfOrNull { widgetPages[it.cosObject] } ?: -1
                    val base = FormFieldInfo(
                        name = name,
                        kind = FormFieldKind.UNKNOWN,
                        readOnly = field.isReadOnly,
                        required = field.isRequired,
                        pageIndex = pageIndex,
                    )
                    fields.add(
                        when (field) {
                            is PDSignatureField -> base.copy(
                                kind = FormFieldKind.SIGNATURE,
                                signed = runCatching { field.signature != null }.getOrDefault(false),
                            )
                            is PDTextField -> base.copy(kind = FormFieldKind.TEXT, value = runCatching { field.valueAsString }.getOrNull().orEmpty(), multiline = field.isMultiline)
                            is PDCheckBox -> base.copy(kind = FormFieldKind.CHECKBOX, value = if (runCatching { field.isChecked }.getOrDefault(false)) "checked" else "unchecked")
                            is PDRadioButton -> base.copy(
                                kind = FormFieldKind.RADIO,
                                value = runCatching { field.valueAsString }.getOrNull().orEmpty(),
                                options = runCatching { field.onValues.toList() }.getOrDefault(emptyList()),
                            )
                            is PDComboBox -> base.copy(
                                kind = FormFieldKind.COMBOBOX,
                                value = runCatching { field.valueAsString }.getOrNull().orEmpty(),
                                options = runCatching { field.options }.getOrNull().orEmpty(),
                            )
                            is PDListBox -> base.copy(
                                kind = FormFieldKind.LISTBOX,
                                value = runCatching { field.valueAsString }.getOrNull().orEmpty(),
                                options = runCatching { field.options }.getOrNull().orEmpty(),
                            )
                            else -> base.copy(value = runCatching { field.valueAsString }.getOrNull().orEmpty())
                        },
                    )
                }
                FormInspection(fields, hasSignatures(doc), fields.isNotEmpty())
            }
        } finally {
            runCatching { doc.close() }
        }
    }

    suspend fun fillForm(
        source: PdfSource,
        password: String? = null,
        values: Map<String, String>,
        flatten: Boolean = false,
        encryption: PdfEncryptionSpec? = null,
        to: OutputStream,
    ): FormFillResult = withContext(Dispatchers.IO) {
        val doc = PdfBoxRuntime.load(appContext, source, password)
        val errors = mutableListOf<String>()
        var filled = 0
        try {
            val form: PDAcroForm = doc.documentCatalog.acroForm ?: throw PdfEditException("This PDF does not contain an AcroForm")
            val fieldsByName = HashMap<String, PDField>()
            for (field in form.fieldTree) {
                val n = field.fullyQualifiedName ?: field.partialName ?: continue
                fieldsByName[n] = field
            }
            for ((name, rawValue) in values) {
                val field = fieldsByName[name] ?: continue
                if (field.isReadOnly) {
                    errors.add("$name is read-only")
                    continue
                }
                if (field is PDSignatureField) {
                    errors.add("$name is a cryptographic signature field and cannot be filled as text")
                    continue
                }
                try {
                    when (field) {
                        is PDTextField -> field.value = rawValue
                        is PDCheckBox -> {
                            val check = rawValue.equals("true", true) || rawValue.equals("checked", true) ||
                                rawValue.equals("on", true) || rawValue == runCatching { field.onValue }.getOrNull()
                            if (check) field.check() else field.unCheck()
                        }
                        is PDRadioButton -> field.setValue(rawValue)
                        is PDComboBox -> field.setValue(rawValue)
                        is PDListBox -> field.setValue(rawValue)
                        else -> {
                            errors.add("$name is not a supported fillable field")
                            continue
                        }
                    }
                    filled++
                } catch (e: Exception) {
                    errors.add("$name: ${e.message ?: "invalid value"}")
                }
            }
            runCatching { form.refreshAppearances() }.onFailure { form.setNeedAppearances(true) }
            if (flatten) {
                try {
                    form.flatten()
                } catch (e: Exception) {
                    throw PdfEditException("Form values were applied but could not be flattened: ${e.message ?: "unsupported field appearance"}", e)
                }
            }
            PdfBoxRuntime.save(doc, to, encryption)
            FormFillResult(filled, errors, flatten)
        } finally {
            runCatching { doc.close() }
        }
    }

    suspend fun hasSignatures(source: PdfSource, password: String? = null): Boolean = withContext(Dispatchers.IO) {
        val doc = PdfBoxRuntime.load(appContext, source, password)
        try {
            hasSignatures(doc)
        } finally {
            runCatching { doc.close() }
        }
    }

    fun hasSignatures(doc: PDDocument): Boolean = runCatching {
        doc.signatureFields.isNotEmpty() || doc.signatureDictionaries.isNotEmpty()
    }.getOrDefault(false)

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    fun decodeBitmapFromLocation(location: String, maxDimension: Int = 4096): Bitmap? {
        return try {
            val bytes = PdfBoxRuntime.inputStream(appContext, location)?.use { it.readLimited(64L * 1024L * 1024L) } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: IOException) {
            null
        }
    }

    private fun InputStream.readLimited(limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw IOException("Image exceeds size limit")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun resolvePageRange(pageCount: Int, start: Int?, end: Int?): IntRange {
        if (pageCount <= 0) return IntRange.EMPTY
        val s = (start ?: 0).coerceIn(0, pageCount - 1)
        val e = (end ?: (pageCount - 1)).coerceIn(0, pageCount - 1)
        return if (s <= e) s..e else e..s
    }

    private fun normalizeRotation(deg: Int): Int = (((deg % 360) + 360) % 360) / 90 * 90

    companion object {
        const val PULP_VERSION = "0.2.0-alpha.2"
        const val MAX_OUTPUT_PAGES = 20_000
        const val MAX_IMAGE_DIMENSION = 4096
        const val MAX_EXTRACTED_IMAGES = 500
        const val MAX_FORM_FIELDS = 2_000
    }
}
