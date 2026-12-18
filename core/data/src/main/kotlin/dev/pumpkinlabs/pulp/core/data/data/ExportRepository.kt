package dev.pumpkinlabs.pulp.core.data.data

import android.content.Context
import android.net.Uri
import dev.pumpkinlabs.pulp.core.common.export.CompressExportOptions
import dev.pumpkinlabs.pulp.core.common.export.FlattenExportOptions
import dev.pumpkinlabs.pulp.core.common.export.PagePlan
import dev.pumpkinlabs.pulp.core.common.export.PdfMetadataEdit
import dev.pumpkinlabs.pulp.core.common.export.RedactionExportOptions
import dev.pumpkinlabs.pulp.core.common.export.RedactionPlan
import dev.pumpkinlabs.pulp.core.common.export.TextOverlaySpec
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.OcrPageText
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.pdf.editor.PdfEditException
import dev.pumpkinlabs.pulp.core.pdf.editor.PdfEncryptionSpec
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Coordinates exports from Pulp's data layer. Every operation writes a complete temporary file
 * first and only then copies it to the user-selected destination. Original documents are never
 * modified.
 */
class ExportRepository(
    private val appContext: Context,
    private val graph: PulpGraph,
) {
    private fun sourceFor(document: DocumentSummary): PdfSource = graph.documents.resolveSource(document)

    /** Writes to a temp file with [block], then copies the finished file to [uri]. */
    suspend fun writeViaTemp(uri: Uri, mimeType: String, block: suspend (OutputStream) -> ExportOutcome): ExportOutcome = withContext(Dispatchers.IO) {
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

    private suspend fun loadAnnotations(documentId: String): Map<Int, List<Annotation>> =
        graph.annotationStore.loadAll(documentId).annotations.groupBy { it.pageIndex }

    suspend fun exportFlattened(
        document: DocumentSummary,
        annotationsByPage: Map<Int, List<Annotation>>? = null,
        toUri: Uri,
        password: String? = null,
        options: FlattenExportOptions = FlattenExportOptions(),
        metadata: PdfMetadataEdit? = null,
        decorations: List<TextOverlaySpec> = emptyList(),
        encryption: PdfEncryptionSpec? = null,
    ): ExportOutcome {
        val annotations = annotationsByPage ?: loadAnnotations(document.id)
        return writeViaTemp(toUri, "application/pdf") { out ->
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
    ): ExportOutcome {
        val ocr = graph.study.getOcrPages(document.id).associateBy { it.pageIndex }
        return writeViaTemp(toUri, "text/plain") { out ->
            graph.documentEditor.extractText(sourceFor(document), password, ocr, out)
        }
    }

    suspend fun exportImagesZip(
        document: DocumentSummary,
        toUri: Uri,
        password: String? = null,
    ): ExportOutcome = writeViaTemp(toUri, "application/zip") { out ->
        graph.documentEditor.extractImages(sourceFor(document), password, out)
    }

    suspend fun exportRedacted(
        document: DocumentSummary,
        annotationsByPage: Map<Int, List<Annotation>>? = null,
        plan: RedactionPlan,
        toUri: Uri,
        password: String? = null,
        options: RedactionExportOptions = RedactionExportOptions(),
        onProgress: ((Int, Int) -> Unit)? = null,
    ): ExportOutcome {
        val annotations = annotationsByPage ?: loadAnnotations(document.id)
        return writeViaTemp(toUri, "application/pdf") { out ->
            graph.rasterExports.redact(sourceFor(document), password, annotations, plan, options, out, onProgress)
        }
    }

    suspend fun exportCompressed(
        document: DocumentSummary,
        annotationsByPage: Map<Int, List<Annotation>>? = null,
        toUri: Uri,
        password: String? = null,
        options: CompressExportOptions = CompressExportOptions(),
        onProgress: ((Int, Int) -> Unit)? = null,
    ): ExportOutcome {
        val annotations = annotationsByPage ?: loadAnnotations(document.id)
        return writeViaTemp(toUri, "application/pdf") { out ->
            graph.rasterExports.compress(sourceFor(document), password, annotations, options, out, onProgress)
        }
    }

    suspend fun exportSearchable(
        document: DocumentSummary,
        ocrPages: Map<Int, OcrPageText>,
        toUri: Uri,
        password: String? = null,
        annotationsByPage: Map<Int, List<Annotation>>? = null,
        dpi: Int = 200,
        onProgress: ((Int, Int) -> Unit)? = null,
    ): ExportOutcome {
        if (ocrPages.isEmpty()) throw PdfEditException("Run OCR on at least one page before exporting a searchable PDF")
        val annotations = annotationsByPage ?: loadAnnotations(document.id)
        val pages = graph.rasterExports.buildRasterPagesForSearch(sourceFor(document), password, annotations, dpi, onProgress)
        return writeViaTemp(toUri, "application/pdf") { out ->
            graph.searchablePdf.build(pages, ocrPages, document.title, out)
        }
    }

    suspend fun rewritePages(
        plan: PagePlan,
        toUri: Uri,
        password: String? = null,
        metadata: PdfMetadataEdit? = null,
        decorations: List<TextOverlaySpec> = emptyList(),
        encryption: PdfEncryptionSpec? = null,
    ): ExportOutcome = writeViaTemp(toUri, "application/pdf") { out ->
        graph.documentEditor.rewritePages(plan, password, metadata, decorations, encryption, out)
    }

    suspend fun updateMetadata(
        document: DocumentSummary,
        edit: PdfMetadataEdit,
        toUri: Uri,
        password: String? = null,
        encryption: PdfEncryptionSpec? = null,
    ): ExportOutcome = writeViaTemp(toUri, "application/pdf") { out ->
        graph.documentEditor.updateMetadata(sourceFor(document), password, edit, encryption, out)
    }

    suspend fun encryptDocument(
        document: DocumentSummary,
        encryption: PdfEncryptionSpec,
        toUri: Uri,
        password: String? = null,
    ): ExportOutcome = writeViaTemp(toUri, "application/pdf") { out ->
        graph.documentEditor.encryptDocument(sourceFor(document), password, encryption, out)
    }

    suspend fun fillForm(
        document: DocumentSummary,
        values: Map<String, String>,
        flatten: Boolean,
        toUri: Uri,
        password: String? = null,
        encryption: PdfEncryptionSpec? = null,
    ): ExportOutcome = writeViaTemp(toUri, "application/pdf") { out ->
        val result = graph.documentEditor.fillForm(sourceFor(document), password, values, flatten, encryption, out)
        ExportOutcome(
            kind = dev.pumpkinlabs.pulp.core.common.export.ExportKind.FLATTENED_PDF,
            pageCount = document.pageCount,
            warnings = result.errors,
        )
    }

    suspend fun exportImagesAsPdf(
        imageLocations: List<String>,
        toUri: Uri,
    ): ExportOutcome = writeViaTemp(toUri, "application/pdf") { out ->
        graph.rasterExports.imagesToPdf(imageLocations, out)
    }

    suspend fun exportPulpProject(
        toUri: Uri,
        passphrase: CharArray?,
        includeDocuments: Boolean,
        note: String = "",
    ) = graph.backup.writeManualBackupToUri(toUri, passphrase, includeDocuments, note)
}
