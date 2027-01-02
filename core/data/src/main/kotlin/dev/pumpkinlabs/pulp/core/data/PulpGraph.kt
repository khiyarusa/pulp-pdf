package dev.pumpkinlabs.pulp.core.data

import android.content.Context
import dev.pumpkinlabs.pulp.core.data.db.PulpDatabase
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfEngine
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfiumEngine

/**
 * Manual dependency container for the thin Kotlin shell. Native PDFium and the Rust core are
 * loaded lazily so cold start stays light.
 */
class PulpGraph private constructor(context: Context) {
    val appContext: Context = context.applicationContext
    val database: PulpDatabase = PulpDatabase.create(appContext)
    val settings: SettingsStore = SettingsStore(appContext)
    val annotationStore: AnnotationStore = AnnotationStore(appContext, database)
    val pdfEngine: PdfEngine by lazy { PdfiumEngine(appContext) }
    val store: PulpStore by lazy { PulpStore(appContext, database, pdfEngine) }
    val prefetcher: SessionPrefetcher by lazy { SessionPrefetcher(store, pdfEngine) }
    val searchIndex: SearchIndex by lazy { SearchIndex(appContext, store) }

    companion object {
        @Volatile
        private var instance: PulpGraph? = null

        fun get(context: Context): PulpGraph =
            instance ?: synchronized(this) {
                instance ?: PulpGraph(context.applicationContext).also { instance = it }
            }
    }
}
