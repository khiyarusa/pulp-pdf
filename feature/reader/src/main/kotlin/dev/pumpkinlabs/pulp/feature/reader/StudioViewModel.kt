package dev.pumpkinlabs.pulp.feature.reader

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.pumpkinlabs.pulp.core.common.export.BlankPageSource
import dev.pumpkinlabs.pulp.core.common.export.CompressExportOptions
import dev.pumpkinlabs.pulp.core.common.export.ExternalPdfPage
import dev.pumpkinlabs.pulp.core.common.export.FlattenExportOptions
import dev.pumpkinlabs.pulp.core.common.export.ImagePageSource
import dev.pumpkinlabs.pulp.core.common.export.NormalizedRect
import dev.pumpkinlabs.pulp.core.common.export.OriginalPage
import dev.pumpkinlabs.pulp.core.common.export.PagePlan
import dev.pumpkinlabs.pulp.core.common.export.PagePlanEditor
import dev.pumpkinlabs.pulp.core.common.export.PageSource
import dev.pumpkinlabs.pulp.core.common.export.PdfMetadataEdit
import dev.pumpkinlabs.pulp.core.common.export.RedactionPlan
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.FormFieldInfo
import dev.pumpkinlabs.pulp.core.common.model.FormFieldKind
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.data.AppLanguage
import dev.pumpkinlabs.pulp.core.data.OpenOutcome
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.ReaderThemeName
import dev.pumpkinlabs.pulp.core.pdf.editor.PdfEncryptionSpec
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSession
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfSource
import dev.pumpkinlabs.pulp.core.ui.i18n.stringsFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class StudioTab { PAGES, DOCUMENT, EXPORT, REDACT, FORMS }

data class StudioUiState(
    val loading: Boolean = true,
    val document: DocumentSummary? = null,
    val passwordRequired: Boolean = false,
    val wrongPassword: Boolean = false,
    val tab: StudioTab = StudioTab.PAGES,
    val plan: PagePlan? = null,
    val selected: Set<Int> = emptySet(),
    val undoPlan: PagePlan? = null,
    val exporting: Boolean = false,
    val status: String? = null,
    val error: String? = null,
    val lastFile: File? = null,
    val metaTitle: String = "",
    val metaAuthor: String = "",
    val metaSubject: String = "",
    val metaKeywords: String = "",
    val pwdUser: String = "",
    val pwdOwner: String = "",
    val compressDpi: Int = 150,
    val compressQuality: Int = 72,
    val compressResult: String? = null,
    val redactPage: Int = 0,
    val redactRegions: List<NormalizedRect> = emptyList(),
    val redactPreview: Bitmap? = null,
    val redactResult: String? = null,
    val formFields: List<FormFieldInfo> = emptyList(),
    val formValues: Map<String, String> = emptyMap(),
    val formLoaded: Boolean = false,
    val formFlatten: Boolean = false,
    val formResult: String? = null,
    val readingTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val language: AppLanguage = AppLanguage.FA,
)

/**
 * Drives the Studio: page plan editing (rotate, delete, duplicate, reorder, extract, merge PDFs and
 * images), metadata and encryption exports, flattening annotated copies, compression, true
 * rasterized redaction with re-extraction verification, and AcroForm filling. Every export writes
 * a new file; the original document is never modified.
 */
class StudioViewModel(application: Application, private val documentId: String) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val store = graph.store
    private var session: PdfSession? = null
    private val externalSessions = HashMap<String, PdfSession>()
    private var password: String? = null
    private val _state = MutableStateFlow(StudioUiState())
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    private val strings get() = stringsFor(_state.value.language)

    init {
        viewModelScope.launch {
            graph.settings.settings.collect { settings ->
                _state.value = _state.value.copy(language = settings.language, readingTheme = settings.readerTheme)
            }
        }
        viewModelScope.launch { openDocument(null) }
    }

    private suspend fun openDocument(candidatePassword: String?) {
        val started = SystemClock.uptimeMillis()
        val document = store.getDocument(documentId)
        if (document == null) {
            _state.value = _state.value.copy(loading = false, error = strings.studioError)
            return
        }
        val outcome = runCatching { store.openSession(document, candidatePassword) }.getOrNull()
        when (outcome) {
            is OpenOutcome.Opened -> {
                closeSessions()
                session = outcome.session
                password = candidatePassword
                val source = store.resolveSource(document)
                val baseUri = when (source) {
                    is PdfSource.LocalFile -> source.file.absolutePath
                    is PdfSource.ContentUri -> source.uri
                    is PdfSource.Bytes -> ""
                }
                val count = outcome.session.pageCount
                val meta = outcome.session.metadata
                val plan = PagePlan(
                    baseUri = baseUri,
                    pages = (0 until count).map { OriginalPage(sourcePage = it) },
                    baseDocumentId = document.id,
                )
                Log.i("PulpStudio", "studio_open doc=${document.id.take(8)} pages=$count ms=${SystemClock.uptimeMillis() - started}")
                _state.value = _state.value.copy(
                    loading = false,
                    document = document,
                    passwordRequired = false,
                    wrongPassword = false,
                    plan = plan,
                    undoPlan = null,
                    selected = emptySet(),
                    metaTitle = meta.title,
                    metaAuthor = meta.author,
                    metaSubject = meta.subject,
                    metaKeywords = meta.keywords,
                    redactPage = 0,
                    redactRegions = emptyList(),
                )
                if (_state.value.tab == StudioTab.REDACT) renderRedactPreview(0)
            }
            is OpenOutcome.PasswordRequired -> {
                _state.value = _state.value.copy(
                    loading = false,
                    document = document,
                    passwordRequired = true,
                    wrongPassword = outcome.wrongAttempt,
                )
            }
            is OpenOutcome.Failed -> {
                _state.value = _state.value.copy(loading = false, document = document, error = strings.studioError)
            }
            null -> _state.value = _state.value.copy(loading = false, document = document, error = strings.studioError)
        }
    }

    fun unlock(candidate: String) {
        _state.value = _state.value.copy(loading = true, wrongPassword = false, error = null)
        viewModelScope.launch { openDocument(candidate) }
    }

    fun setTab(tab: StudioTab) {
        _state.value = _state.value.copy(tab = tab)
        when (tab) {
            StudioTab.FORMS -> if (!_state.value.formLoaded) loadForms()
            StudioTab.REDACT -> if (_state.value.redactPreview == null) viewModelScope.launch { renderRedactPreview(_state.value.redactPage) }
            else -> Unit
        }
    }

    // ---------------------------------------------------------------------------------------
    // Page plan editing
    // ---------------------------------------------------------------------------------------

    private fun updatePlan(transform: (PagePlan) -> PagePlan) {
        val current = _state.value.plan ?: return
        val next = transform(current)
        if (next == current) return
        _state.value = _state.value.copy(plan = next, undoPlan = current, selected = emptySet(), status = null, error = null)
    }

    fun toggleSelect(index: Int) {
        val selected = _state.value.selected
        _state.value = _state.value.copy(selected = if (index in selected) selected - index else selected + index)
    }

    fun clearSelection() {
        _state.value = _state.value.copy(selected = emptySet())
    }

    fun rotateSelected(quarterTurns: Int) {
        val selected = _state.value.selected
        if (selected.isEmpty()) return
        updatePlan { PagePlanEditor.rotate(it, selected, quarterTurns) }
        Log.i("PulpStudio", "pages_rotate turns=$quarterTurns count=${selected.size}")
    }

    fun deleteSelected() {
        val selected = _state.value.selected
        if (selected.isEmpty()) return
        updatePlan { PagePlanEditor.remove(it, selected) }
        Log.i("PulpStudio", "pages_delete count=${selected.size} remaining=${_state.value.plan?.pageCount ?: 0}")
    }

    fun duplicateSelected() {
        val selected = _state.value.selected
        if (selected.isEmpty()) return
        updatePlan { PagePlanEditor.duplicate(it, selected) }
        Log.i("PulpStudio", "pages_duplicate count=${selected.size} total=${_state.value.plan?.pageCount ?: 0}")
    }

    fun moveSelected(delta: Int) {
        val selected = _state.value.selected
        if (selected.isEmpty()) return
        val index = if (delta < 0) selected.min() else selected.max()
        updatePlan { PagePlanEditor.move(it, index, index + delta) }
    }

    fun addBlank() {
        updatePlan { PagePlanEditor.insert(it, it.pages.size, listOf(BlankPageSource())) }
        Log.i("PulpStudio", "pages_add_blank total=${_state.value.plan?.pageCount ?: 0}")
    }

    fun addImage(uri: String, name: String) {
        updatePlan { PagePlanEditor.insert(it, it.pages.size, listOf(ImagePageSource(uri = uri, displayName = name.ifBlank { "Image" }))) }
        Log.i("PulpStudio", "pages_add_image name_len=${name.length} total=${_state.value.plan?.pageCount ?: 0}")
    }

    fun mergePdf(uri: String) {
        if (uri.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val external = externalSessions[uri] ?: graph.pdfEngine.open(PdfSource.ContentUri(uri)).also { externalSessions[uri] = it }
                val pages = (0 until external.pageCount).map { ExternalPdfPage(documentId = "ext-${uri.hashCode()}", uri = uri, pageIndex = it) }
                updatePlan { PagePlanEditor.insert(it, it.pages.size, pages) }
                Log.i("PulpStudio", "pages_merge_pdf pages=${pages.size} total=${_state.value.plan?.pageCount ?: 0}")
            }.onFailure {
                _state.value = _state.value.copy(error = strings.studioError)
            }
        }
    }

    fun extractSelected() {
        val selected = _state.value.selected
        if (selected.isEmpty()) return
        updatePlan { PagePlanEditor.extract(it, selected) }
        Log.i("PulpStudio", "pages_extract kept=${_state.value.plan?.pageCount ?: 0}")
    }

    fun undo() {
        val undo = _state.value.undoPlan ?: return
        _state.value = _state.value.copy(plan = undo, undoPlan = null, selected = emptySet())
    }

    fun resetPlan() {
        val current = _state.value.plan ?: return
        val doc = _state.value.document ?: return
        val fresh = PagePlan(
            baseUri = current.baseUri,
            pages = (0 until doc.pageCount).map { OriginalPage(sourcePage = it) },
            baseDocumentId = doc.id,
        )
        _state.value = _state.value.copy(plan = fresh, undoPlan = current, selected = emptySet())
    }

    suspend fun thumbnail(page: PageSource): Bitmap? = withContext(Dispatchers.IO) {
        try {
            when (page) {
                is OriginalPage -> {
                    val active = session ?: return@withContext null
                    active.renderPageToWidth(page.sourcePage.coerceIn(0, active.pageCount - 1), THUMB_WIDTH_PX)?.first
                }
                is ExternalPdfPage -> {
                    val external = externalSessions[page.uri] ?: graph.pdfEngine.open(PdfSource.ContentUri(page.uri)).also { externalSessions[page.uri] = it }
                    external.renderPageToWidth(page.pageIndex.coerceIn(0, external.pageCount - 1), THUMB_WIDTH_PX)?.first
                }
                is ImagePageSource -> graph.documentEditor.decodeBitmapFromLocation(page.uri, 320)
                is BlankPageSource -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun metadataEdit(): PdfMetadataEdit = PdfMetadataEdit(
        title = _state.value.metaTitle.trim(),
        author = _state.value.metaAuthor.trim(),
        subject = _state.value.metaSubject.trim(),
        keywords = _state.value.metaKeywords.trim(),
    )

    private fun beginExport() {
        _state.value = _state.value.copy(exporting = true, status = strings.studioExporting, error = null, lastFile = null)
    }

    private fun failExport(message: String) {
        _state.value = _state.value.copy(exporting = false, status = null, error = message)
    }

    // ---------------------------------------------------------------------------------------
    // Page-plan export
    // ---------------------------------------------------------------------------------------

    fun saveCopy() {
        val plan = _state.value.plan ?: return
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val (file, outcome) = graph.exports.rewritePagesToShare(
                    name = "pulp-studio-pages-${System.currentTimeMillis()}.pdf",
                    plan = plan,
                    password = password,
                    metadata = metadataEdit().takeIf { it.title.isNotBlank() || it.author.isNotBlank() },
                )
                val elapsed = (SystemClock.uptimeMillis() - started).toInt()
                var verifiedPages = -1
                runCatching {
                    graph.pdfEngine.open(PdfSource.LocalFile(file)).use { opened -> verifiedPages = opened.pageCount }
                }
                Log.i(
                    "PulpStudio",
                    "pages_save doc=${doc.id.take(8)} pages=${outcome.pageCount} verified_pages=$verifiedPages bytes=${outcome.byteCount} ms=$elapsed",
                )
                _state.value = _state.value.copy(exporting = false, status = strings.studioSaved, lastFile = file)
            } catch (e: Throwable) {
                Log.w("PulpStudio", "pages_save_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Metadata, encryption, flatten, text, images, compression
    // ---------------------------------------------------------------------------------------

    fun setMetaTitle(value: String) { _state.value = _state.value.copy(metaTitle = value) }
    fun setMetaAuthor(value: String) { _state.value = _state.value.copy(metaAuthor = value) }
    fun setMetaSubject(value: String) { _state.value = _state.value.copy(metaSubject = value) }
    fun setMetaKeywords(value: String) { _state.value = _state.value.copy(metaKeywords = value) }
    fun setPwdUser(value: String) { _state.value = _state.value.copy(pwdUser = value) }
    fun setPwdOwner(value: String) { _state.value = _state.value.copy(pwdOwner = value) }
    fun setCompressDpi(value: Int) { _state.value = _state.value.copy(compressDpi = value) }
    fun setCompressQuality(value: Int) { _state.value = _state.value.copy(compressQuality = value) }

    fun saveMetadata() {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        val edit = metadataEdit()
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val (file, outcome) = graph.exports.metadataToShare(doc, "pulp-metadata-${System.currentTimeMillis()}.pdf", edit, password)
                var verified = false
                runCatching {
                    graph.pdfEngine.open(PdfSource.LocalFile(file)).use { opened ->
                        verified = opened.metadata.title == edit.title && opened.metadata.author == edit.author
                    }
                }
                Log.i(
                    "PulpStudio",
                    "metadata_save title_len=${edit.title.length} author_len=${edit.author.length} verified=$verified bytes=${outcome.byteCount} ms=${SystemClock.uptimeMillis() - started}",
                )
                _state.value = _state.value.copy(exporting = false, status = strings.studioSaved, lastFile = file)
            } catch (e: Throwable) {
                Log.w("PulpStudio", "metadata_save_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    fun encryptSave() {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        val user = _state.value.pwdUser.trim()
        val owner = _state.value.pwdOwner.trim().ifBlank { user }
        if (user.isEmpty()) {
            _state.value = _state.value.copy(error = strings.studioError)
            return
        }
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val encryption = PdfEncryptionSpec(userPassword = user, ownerPassword = owner)
                val (file, outcome) = graph.exports.encryptToShare(doc, "pulp-protected-${System.currentTimeMillis()}.pdf", encryption, password)
                var locked = false
                runCatching {
                    graph.pdfEngine.open(PdfSource.LocalFile(file)).use { }
                }.onFailure { error ->
                    locked = error is PdfOpenException && error.kind == OpenErrorKind.PASSWORD_REQUIRED
                }
                Log.i(
                    "PulpStudio",
                    "encrypt_save verified_locked=$locked bytes=${outcome.byteCount} ms=${SystemClock.uptimeMillis() - started}",
                )
                _state.value = _state.value.copy(exporting = false, status = strings.studioSaved, lastFile = file)
            } catch (e: Throwable) {
                Log.w("PulpStudio", "encrypt_save_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    fun flattenSave() {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val (file, outcome) = graph.exports.flattenToShare(
                    document = doc,
                    name = "pulp-flattened-${System.currentTimeMillis()}.pdf",
                    password = password,
                    options = FlattenExportOptions(),
                    metadata = metadataEdit().takeIf { it.title.isNotBlank() || it.author.isNotBlank() },
                )
                Log.i(
                    "PulpStudio",
                    "flatten_save pages=${outcome.pageCount} annotated_pages=${outcome.annotatedPages} bytes=${outcome.byteCount} ms=${SystemClock.uptimeMillis() - started}",
                )
                _state.value = _state.value.copy(exporting = false, status = strings.studioSaved, lastFile = file)
            } catch (e: Throwable) {
                Log.w("PulpStudio", "flatten_save_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    fun textSave() {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val (file, outcome) = graph.exports.textToShare(doc, "pulp-text-${System.currentTimeMillis()}.txt", password)
                Log.i(
                    "PulpStudio",
                    "text_save pages=${outcome.pageCount} bytes=${outcome.byteCount} ms=${SystemClock.uptimeMillis() - started}",
                )
                _state.value = _state.value.copy(exporting = false, status = strings.studioSaved, lastFile = file)
            } catch (e: Throwable) {
                Log.w("PulpStudio", "text_save_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    fun imagesZipSave() {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val (file, outcome) = graph.exports.imagesZipToShare(doc, "pulp-images-${System.currentTimeMillis()}.zip", password)
                Log.i(
                    "PulpStudio",
                    "images_save bytes=${outcome.byteCount} ms=${SystemClock.uptimeMillis() - started}",
                )
                _state.value = _state.value.copy(exporting = false, status = strings.studioSaved, lastFile = file)
            } catch (e: Throwable) {
                Log.w("PulpStudio", "images_save_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    fun compressSave() {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        val dpi = _state.value.compressDpi
        val quality = _state.value.compressQuality
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val before = File(doc.localPath.orEmpty()).takeIf { it.exists() }?.length() ?: doc.sizeBytes
                val (file, outcome) = graph.exports.compressToShare(
                    document = doc,
                    name = "pulp-compressed-${System.currentTimeMillis()}.pdf",
                    password = password,
                    options = CompressExportOptions(dpi = dpi, jpegQuality = quality, flattenAnnotations = true),
                )
                val after = file.length()
                var verifiedPages = -1
                runCatching {
                    graph.pdfEngine.open(PdfSource.LocalFile(file)).use { opened -> verifiedPages = opened.pageCount }
                }
                Log.i(
                    "PulpStudio",
                    "compress_save dpi=$dpi quality=$quality before_bytes=$before after_bytes=$after verified_pages=$verifiedPages ms=${SystemClock.uptimeMillis() - started}",
                )
                _state.value = _state.value.copy(
                    exporting = false,
                    status = strings.studioSaved,
                    compressResult = strings.studioCompressDone(before, after),
                    lastFile = file,
                )
            } catch (e: Throwable) {
                Log.w("PulpStudio", "compress_save_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Redaction
    // ---------------------------------------------------------------------------------------

    fun setRedactPage(page: Int) {
        val count = _state.value.plan?.pageCount ?: return
        val target = page.coerceIn(0, (count - 1).coerceAtLeast(0))
        _state.value = _state.value.copy(redactPage = target, redactRegions = emptyList(), redactResult = null)
        viewModelScope.launch { renderRedactPreview(target) }
    }

    private suspend fun renderRedactPreview(pageIndex: Int) {
        val active = session ?: return
        val bitmap = withContext(Dispatchers.IO) {
            runCatching { active.renderPageToWidth(pageIndex, REDACT_PREVIEW_PX)?.first }.getOrNull()
        }
        _state.value = _state.value.copy(redactPreview = bitmap)
    }

    fun addRedactRegion(rect: NormalizedRect) {
        _state.value = _state.value.copy(redactRegions = _state.value.redactRegions + rect.normalized(), redactResult = null)
    }

    fun clearRedactRegions() {
        _state.value = _state.value.copy(redactRegions = emptyList(), redactResult = null)
    }

    fun redactExport() {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        val regions = _state.value.redactRegions
        val page = _state.value.redactPage
        if (regions.isEmpty()) {
            _state.value = _state.value.copy(redactResult = strings.studioRedactDone(false))
            return
        }
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val originalText = runCatching { session?.extractText(page) }.getOrNull().orEmpty()
                val (file, outcome) = graph.exports.redactToShare(
                    document = doc,
                    name = "pulp-redacted-${System.currentTimeMillis()}.pdf",
                    plan = RedactionPlan(mapOf(page to regions)),
                    password = password,
                )
                var afterText = ""
                runCatching {
                    graph.pdfEngine.open(PdfSource.LocalFile(file)).use { opened ->
                        if (page < opened.pageCount) afterText = opened.extractText(page)
                    }
                }
                val removed = originalText.isNotBlank() && afterText.isBlank()
                Log.i(
                    "PulpStudio",
                    "redact_export page=${page + 1} regions=${regions.size} before_chars=${originalText.length} after_chars=${afterText.length} removed=$removed bytes=${outcome.byteCount} ms=${SystemClock.uptimeMillis() - started}",
                )
                _state.value = _state.value.copy(
                    exporting = false,
                    status = strings.studioSaved,
                    redactResult = strings.studioRedactDone(removed),
                    redactRegions = emptyList(),
                    lastFile = file,
                )
            } catch (e: Throwable) {
                Log.w("PulpStudio", "redact_export_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Forms
    // ---------------------------------------------------------------------------------------

    private fun loadForms() {
        val doc = _state.value.document ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val inspection = runCatching { graph.exports.inspectForms(doc, password) }.getOrNull()
            val fields = inspection?.fields.orEmpty()
            val values = LinkedHashMap<String, String>()
            for (field in fields) {
                values[field.name] = when (field.kind) {
                    FormFieldKind.CHECKBOX -> if (field.value == "checked") "true" else "false"
                    else -> field.value
                }
            }
            Log.i("PulpStudio", "forms_inspect fields=${fields.size} has_forms=${inspection?.hasForms ?: false}")
            _state.value = _state.value.copy(formFields = fields, formValues = values, formLoaded = true)
        }
    }

    fun setFormValue(name: String, value: String) {
        _state.value = _state.value.copy(formValues = _state.value.formValues + (name to value))
    }

    fun toggleFormFlatten() {
        _state.value = _state.value.copy(formFlatten = !_state.value.formFlatten)
    }

    fun saveForm() {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        val values = _state.value.formValues
        val flatten = _state.value.formFlatten
        beginExport()
        viewModelScope.launch(Dispatchers.IO) {
            val started = SystemClock.uptimeMillis()
            try {
                val (file, result) = graph.exports.fillFormToShare(
                    document = doc,
                    name = "pulp-form-${System.currentTimeMillis()}.pdf",
                    values = values,
                    flatten = flatten,
                    password = password,
                )
                var verified = 0
                runCatching {
                    val recheck = graph.documentEditor.inspectForms(PdfSource.LocalFile(file))
                    for (field in recheck.fields) {
                        val expected = values[field.name] ?: continue
                        val actual = when (field.kind) {
                            FormFieldKind.CHECKBOX -> if (field.value == "checked") "true" else "false"
                            else -> field.value
                        }
                        if (actual == expected) verified++
                    }
                }
                Log.i(
                    "PulpStudio",
                    "form_save fields=${_state.value.formFields.size} filled=${result.filledFields} errors=${result.errors.size} verified=$verified flatten=$flatten bytes=${file.length()} ms=${SystemClock.uptimeMillis() - started}",
                )
                _state.value = _state.value.copy(
                    exporting = false,
                    status = strings.studioSaved,
                    formResult = strings.studioFormDone(result.filledFields),
                    lastFile = file,
                )
            } catch (e: Throwable) {
                Log.w("PulpStudio", "form_save_failed ${e.message}")
                failExport(strings.studioError)
            }
        }
    }

    private fun closeSessions() {
        runCatching { session?.close() }
        session = null
        for (open in externalSessions.values) runCatching { open.close() }
        externalSessions.clear()
    }

    override fun onCleared() {
        closeSessions()
        super.onCleared()
    }

    companion object {
        private const val THUMB_WIDTH_PX = 180
        private const val REDACT_PREVIEW_PX = 760

        fun factory(documentId: String) = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                StudioViewModel(app, documentId)
            }
        }
    }
}
