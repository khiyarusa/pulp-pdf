package dev.pumpkinlabs.pulp.core.data

import android.net.Uri
import dev.pumpkinlabs.pulp.core.common.export.CompressExportOptions
import dev.pumpkinlabs.pulp.core.common.export.ExportKind
import dev.pumpkinlabs.pulp.core.common.export.FlattenExportOptions
import dev.pumpkinlabs.pulp.core.common.export.PagePlan
import dev.pumpkinlabs.pulp.core.common.export.PdfMetadataEdit
import dev.pumpkinlabs.pulp.core.common.export.RedactionExportOptions
import dev.pumpkinlabs.pulp.core.common.export.RedactionPlan
import dev.pumpkinlabs.pulp.core.common.export.TextOverlaySpec
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.BrushTexture
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.pdf.editor.FormInspection
import dev.pumpkinlabs.pulp.core.pdf.editor.FormFillResult
import dev.pumpkinlabs.pulp.core.pdf.editor.PdfEditException
import dev.pumpkinlabs.pulp.core.pdf.editor.PdfEncryptionSpec
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import dev.pumpkinlabs.pulp.core.rust.AnnotationRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Coordinates exports from Pulp's data layer. Every operation writes a complete temporary file
 * first and only then copies it to the destination. Original documents are never modified.
 */
class ExportRepository(private val graph: PulpGraph) {
    private val appContext get() = graph.appContext

    fun sourceFor(document: DocumentSummary): PdfSource = graph.store.resolveSource(document)

    /** Writes to a temp file with [block], then copies the finished file to [uri]. */
    suspend fun writeViaTemp(
        uri: Uri,
        block: suspend (OutputStream) -> ExportOutcome,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        val tmp = File.createTempFile("pulp-export-", ".tmp", appContext.cacheDir)
        try {
            val outcome = FileOutputStream(tmp).use { out -> block(out) }
            val length = tmp.length()
            val dest = appContext.contentResolver.openOutputStream(uri, "wt")
                ?: throw PdfEditException("The export destination could not be opened")
            dest.use { out ->
                FileInputStream(tmp).use { input ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
                out.flush()
            }
            outcome.copy(byteCount = length)
        } catch (e: IOException) {
            throw PdfEditException("The export could not be written: ${e.message ?: "storage error"}", e)
        } finally {
            runCatching { tmp.delete() }
        }
    }

    /** Writes a finished export into the app's share folder so it can be shared or inspected. */
    suspend fun writeToShareFolder(
        name: String,
        block: suspend (OutputStream) -> ExportOutcome,
    ): Pair<File, ExportOutcome> = withContext(Dispatchers.IO) {
        val dir = File(appContext.cacheDir, "share").apply { mkdirs() }
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "pulp-export" }
        val file = File(dir, safeName)
        val tmp = File(dir, "$safeName.tmp")
        try {
            val outcome = FileOutputStream(tmp).use { out -> block(out) }
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                FileInputStream(tmp).use { input -> FileOutputStream(file).use { out -> input.copyTo(out) } }
                tmp.delete()
            }
            file to outcome.copy(byteCount = file.length())
        } catch (e: IOException) {
            runCatching { tmp.delete() }
            throw PdfEditException("The export could not be written: ${e.message ?: "storage error"}", e)
        }
    }

    private suspend fun loadAnnotations(documentId: String): Map<Int, List<Annotation>> =
        graph.annotationStore.loadForDocument(documentId).annotations
            .map { it.toLegacyAnnotation() }
            .groupBy { it.pageIndex }

    suspend fun exportFlattened(
        document: DocumentSummary,
        toUri: Uri,
        password: String? = null,
        annotationsByPage: Map<Int, List<Annotation>>? = null,
        options: FlattenExportOptions = FlattenExportOptions(),
        metadata: PdfMetadataEdit? = null,
        decorations: List<TextOverlaySpec> = emptyList(),
        encryption: PdfEncryptionSpec? = null,
    ): ExportOutcome {
        val annotations = annotationsByPage ?: loadAnnotations(document.id)
        return writeViaTemp(toUri) { out ->
            graph.documentEditor.flattenAnnotations(
                source = sourceFor(document),
                password = password,
                annotationsByPage = annotations,
                options = options,
                metadata = metadata,
                decorations = decorations,
                encryption = encryption,
                to = out,
            )
        }
    }

    suspend fun exportText(
        document: DocumentSummary,
        toUri: Uri,
        password: String? = null,
    ): ExportOutcome = writeViaTemp(toUri) { out ->
        graph.documentEditor.extractText(sourceFor(document), password, emptyMap(), out)
    }

    suspend fun exportImagesZip(
        document: DocumentSummary,
        toUri: Uri,
        password: String? = null,
    ): ExportOutcome = writeViaTemp(toUri) { out ->
        graph.documentEditor.extractImages(sourceFor(document), password, out)
    }

    suspend fun exportRedacted(
        document: DocumentSummary,
        plan: RedactionPlan,
        toUri: Uri,
        password: String? = null,
        annotationsByPage: Map<Int, List<Annotation>>? = null,
        options: RedactionExportOptions = RedactionExportOptions(),
        onProgress: ((Int, Int) -> Unit)? = null,
    ): ExportOutcome {
        val annotations = annotationsByPage ?: loadAnnotations(document.id)
        return writeViaTemp(toUri) { out ->
            graph.rasterExports.redact(sourceFor(document), password, annotations, plan, options, out, onProgress)
        }
    }

    suspend fun exportCompressed(
        document: DocumentSummary,
        toUri: Uri,
        password: String? = null,
        annotationsByPage: Map<Int, List<Annotation>>? = null,
        options: CompressExportOptions = CompressExportOptions(),
        onProgress: ((Int, Int) -> Unit)? = null,
    ): ExportOutcome {
        val annotations = annotationsByPage ?: loadAnnotations(document.id)
        return writeViaTemp(toUri) { out ->
            graph.rasterExports.compress(sourceFor(document), password, annotations, options, out, onProgress)
        }
    }

    suspend fun rewritePages(
        plan: PagePlan,
        toUri: Uri,
        password: String? = null,
        metadata: PdfMetadataEdit? = null,
        decorations: List<TextOverlaySpec> = emptyList(),
        encryption: PdfEncryptionSpec? = null,
    ): ExportOutcome = writeViaTemp(toUri) { out ->
        graph.documentEditor.rewritePages(plan, password, metadata, decorations, encryption, out)
    }

    suspend fun updateMetadata(
        document: DocumentSummary,
        edit: PdfMetadataEdit,
        toUri: Uri,
        password: String? = null,
        encryption: PdfEncryptionSpec? = null,
    ): ExportOutcome = writeViaTemp(toUri) { out ->
        graph.documentEditor.updateMetadata(sourceFor(document), password, edit, encryption, out)
    }

    suspend fun encryptDocument(
        document: DocumentSummary,
        encryption: PdfEncryptionSpec,
        toUri: Uri,
        password: String? = null,
    ): ExportOutcome = writeViaTemp(toUri) { out ->
        graph.documentEditor.encryptDocument(sourceFor(document), password, encryption, out)
    }

    suspend fun inspectForms(document: DocumentSummary, password: String? = null): FormInspection =
        graph.documentEditor.inspectForms(sourceFor(document), password)

    suspend fun fillForm(
        document: DocumentSummary,
        values: Map<String, String>,
        flatten: Boolean,
        toUri: Uri,
        password: String? = null,
        encryption: PdfEncryptionSpec? = null,
    ): FormFillResult = withContext(Dispatchers.IO) {
        var filled: FormFillResult? = null
        writeViaTemp(toUri) { out ->
            val result = graph.documentEditor.fillForm(sourceFor(document), password, values, flatten, encryption, out)
            filled = result
            ExportOutcome(
                kind = ExportKind.FLATTENED_PDF,
                pageCount = document.pageCount,
                warnings = result.errors,
            )
        }
        filled ?: FormFillResult(0, listOf("Form fill produced no result"), flatten)
    }

    suspend fun exportImagesAsPdf(
        imageLocations: List<String>,
        toUri: Uri,
    ): ExportOutcome = writeViaTemp(toUri) { out ->
        graph.rasterExports.imagesToPdf(imageLocations, out)
    }

    // ---------------------------------------------------------------------------------------
    // Share-folder exports (written to cache/share so they can be shared or verified in place)
    // ---------------------------------------------------------------------------------------

    suspend fun rewritePagesToShare(
        name: String,
        plan: PagePlan,
        password: String? = null,
        metadata: PdfMetadataEdit? = null,
        decorations: List<TextOverlaySpec> = emptyList(),
        encryption: PdfEncryptionSpec? = null,
    ): Pair<File, ExportOutcome> = writeToShareFolder(name) { out ->
        graph.documentEditor.rewritePages(plan, password, metadata, decorations, encryption, out)
    }

    suspend fun flattenToShare(
        document: DocumentSummary,
        name: String,
        password: String? = null,
        options: FlattenExportOptions = FlattenExportOptions(),
        metadata: PdfMetadataEdit? = null,
        decorations: List<TextOverlaySpec> = emptyList(),
        encryption: PdfEncryptionSpec? = null,
    ): Pair<File, ExportOutcome> {
        val annotations = loadAnnotations(document.id)
        return writeToShareFolder(name) { out ->
            graph.documentEditor.flattenAnnotations(
                source = sourceFor(document),
                password = password,
                annotationsByPage = annotations,
                options = options,
                metadata = metadata,
                decorations = decorations,
                encryption = encryption,
                to = out,
            )
        }
    }

    suspend fun metadataToShare(
        document: DocumentSummary,
        name: String,
        edit: PdfMetadataEdit,
        password: String? = null,
        encryption: PdfEncryptionSpec? = null,
    ): Pair<File, ExportOutcome> = writeToShareFolder(name) { out ->
        graph.documentEditor.updateMetadata(sourceFor(document), password, edit, encryption, out)
    }

    suspend fun encryptToShare(
        document: DocumentSummary,
        name: String,
        encryption: PdfEncryptionSpec,
        password: String? = null,
    ): Pair<File, ExportOutcome> = writeToShareFolder(name) { out ->
        graph.documentEditor.encryptDocument(sourceFor(document), password, encryption, out)
    }

    suspend fun textToShare(
        document: DocumentSummary,
        name: String,
        password: String? = null,
    ): Pair<File, ExportOutcome> = writeToShareFolder(name) { out ->
        graph.documentEditor.extractText(sourceFor(document), password, emptyMap(), out)
    }

    suspend fun imagesZipToShare(
        document: DocumentSummary,
        name: String,
        password: String? = null,
    ): Pair<File, ExportOutcome> = writeToShareFolder(name) { out ->
        graph.documentEditor.extractImages(sourceFor(document), password, out)
    }

    suspend fun compressToShare(
        document: DocumentSummary,
        name: String,
        password: String? = null,
        options: CompressExportOptions = CompressExportOptions(),
        onProgress: ((Int, Int) -> Unit)? = null,
    ): Pair<File, ExportOutcome> {
        val annotations = loadAnnotations(document.id)
        return writeToShareFolder(name) { out ->
            graph.rasterExports.compress(sourceFor(document), password, annotations, options, out, onProgress)
        }
    }

    suspend fun redactToShare(
        document: DocumentSummary,
        name: String,
        plan: RedactionPlan,
        password: String? = null,
        options: RedactionExportOptions = RedactionExportOptions(),
        onProgress: ((Int, Int) -> Unit)? = null,
    ): Pair<File, ExportOutcome> {
        val annotations = loadAnnotations(document.id)
        return writeToShareFolder(name) { out ->
            graph.rasterExports.redact(sourceFor(document), password, annotations, plan, options, out, onProgress)
        }
    }

    suspend fun fillFormToShare(
        document: DocumentSummary,
        name: String,
        values: Map<String, String>,
        flatten: Boolean,
        password: String? = null,
        encryption: PdfEncryptionSpec? = null,
    ): Pair<File, FormFillResult> {
        var result: FormFillResult? = null
        val pair = writeToShareFolder(name) { out ->
            val filled = graph.documentEditor.fillForm(sourceFor(document), password, values, flatten, encryption, out)
            result = filled
            ExportOutcome(
                kind = ExportKind.FLATTENED_PDF,
                pageCount = document.pageCount,
                warnings = filled.errors,
            )
        }
        return pair.first to (result ?: FormFillResult(0, listOf("Form fill produced no result"), flatten))
    }
}

/** Converts a v2 Rust annotation record into the shared rendering model used by exports. */
internal fun AnnotationRecord.toLegacyAnnotation(): Annotation = Annotation(
    id = id,
    documentId = documentId,
    pageIndex = pageIndex,
    type = AnnotationType.entries.getOrElse(typeOrdinal) { AnnotationType.INK },
    style = AnnotationStyle(
        colorArgb = style.colorArgb,
        alpha = style.alpha,
        widthPt = style.widthPt,
        brush = BrushKind.entries.getOrElse(style.brushOrdinal) { BrushKind.BALLPOINT },
        texture = BrushTexture.entries.getOrElse(style.textureOrdinal) { BrushTexture.SMOOTH },
        smoothing = style.smoothing,
        pressureEnabled = style.pressureEnabled,
        taper = style.taper,
        fontSizePt = style.fontSizePt,
        fillColorArgb = style.fillColorArgb,
        seed = style.seed,
    ),
    points = points.map { StrokePoint(it.x, it.y, it.pressure, it.tilt, it.timestampMs) },
    rects = rects.map { PageBox(it.left, it.top, it.right, it.bottom) },
    text = text,
    imageBytes = imageBytes,
    imageMime = imageMime,
    rotationDeg = rotationDeg,
    zIndex = zIndex,
    groupId = groupId,
    locked = locked,
    pageWidthPt = pageWidthPt,
    pageHeightPt = pageHeightPt,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
