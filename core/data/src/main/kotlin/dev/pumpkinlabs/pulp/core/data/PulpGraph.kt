package dev.pumpkinlabs.pulp.core.data

import android.content.Context
import dev.pumpkinlabs.pulp.core.data.data.AnnotationStore
import dev.pumpkinlabs.pulp.core.data.data.BackupManager
import dev.pumpkinlabs.pulp.core.data.data.DocumentRepository
import dev.pumpkinlabs.pulp.core.data.data.DraftStore
import dev.pumpkinlabs.pulp.core.data.data.ExportRepository
import dev.pumpkinlabs.pulp.core.data.data.SettingsRepository
import dev.pumpkinlabs.pulp.core.data.data.StudyRepository
import dev.pumpkinlabs.pulp.core.data.db.PulpDatabase
import dev.pumpkinlabs.pulp.core.pdf.editor.PdfDocumentEditor
import dev.pumpkinlabs.pulp.core.pdf.editor.RasterExportManager
import dev.pumpkinlabs.pulp.core.pdf.editor.SearchablePdfBuilder
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfEngine
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfiumEngine
import dev.pumpkinlabs.pulp.core.pdf.ocr.OcrEngine
import dev.pumpkinlabs.pulp.core.pdf.ocr.TesseractOcrEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container. Pulp is intentionally small enough not to need a DI framework;
 * this graph keeps construction explicit and makes background workers independent of the UI.
 */
class PulpGraph private constructor(context: Context) {
    val appContext: Context = context.applicationContext
    val appVersion: String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { APP_VERSION }
    /** Process-wide IO scope for cleanup work that must outlive a cleared ViewModel/activity. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val database: PulpDatabase = PulpDatabase.create(appContext)
    val settings: SettingsRepository = SettingsRepository(appContext)
    val annotationStore: AnnotationStore = AnnotationStore(appContext, database)
    val draftStore: DraftStore = DraftStore(appContext)
    val study: StudyRepository = StudyRepository(database)
    // Native PDFium/Tesseract/PDFBox initialization is deferred until a document or export needs
    // it, keeping cold startup light on low-end devices.
    val pdfEngine: PdfEngine by lazy { PdfiumEngine(appContext) }
    val documentEditor: PdfDocumentEditor by lazy { PdfDocumentEditor(appContext) }
    val documents: DocumentRepository by lazy { DocumentRepository(appContext, database, pdfEngine, annotationStore) }
    val backup: BackupManager by lazy { BackupManager(appContext, database, annotationStore, settings, APP_VERSION) }
    val rasterExports: RasterExportManager by lazy { RasterExportManager(appContext, pdfEngine) }
    val ocrEngine: OcrEngine by lazy { TesseractOcrEngine(appContext) }
    val searchablePdf: SearchablePdfBuilder by lazy { SearchablePdfBuilder(appContext) }
    val exports: ExportRepository by lazy { ExportRepository(appContext, this) }

    companion object {
        const val APP_VERSION = "0.5.0-alpha.1"
        @Volatile
        private var instance: PulpGraph? = null

        fun get(context: Context): PulpGraph =
            instance ?: synchronized(this) {
                instance ?: PulpGraph(context.applicationContext).also { instance = it }
            }
    }
}
