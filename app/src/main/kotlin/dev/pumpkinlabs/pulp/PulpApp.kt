@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.pumpkinlabs.pulp

import android.app.Application
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.data.AppSettings
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.data.DocumentKind
import dev.pumpkinlabs.pulp.core.data.ReflowFormats
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.stringsFor
import dev.pumpkinlabs.pulp.core.ui.motion.LocalReduceMotion
import dev.pumpkinlabs.pulp.core.ui.motion.rememberReduceMotion
import dev.pumpkinlabs.pulp.core.ui.theme.PulpTheme
import dev.pumpkinlabs.pulp.feature.library.LibraryScreen
import dev.pumpkinlabs.pulp.feature.library.LibraryViewModel
import dev.pumpkinlabs.pulp.feature.reader.ArchiveScreen
import dev.pumpkinlabs.pulp.feature.reader.BackupScreen
import dev.pumpkinlabs.pulp.feature.reader.CodeScreen
import dev.pumpkinlabs.pulp.feature.reader.ComicScreen
import dev.pumpkinlabs.pulp.feature.reader.ImageScreen
import dev.pumpkinlabs.pulp.feature.reader.MediaScreen
import dev.pumpkinlabs.pulp.feature.reader.ReaderScreen
import dev.pumpkinlabs.pulp.feature.reader.ReflowScreen
import dev.pumpkinlabs.pulp.feature.reader.SheetScreen
import dev.pumpkinlabs.pulp.feature.reader.SlidesScreen
import dev.pumpkinlabs.pulp.feature.reader.StudyScreen
import dev.pumpkinlabs.pulp.feature.reader.StudioScreen
import dev.pumpkinlabs.pulp.feature.reader.SubtitleScreen
import dev.pumpkinlabs.pulp.feature.reader.ReaderViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow

/**
 * Root of the Pulp shell: language/RTL + theme providers, the library ↔ reader shared-element
 * host and incoming VIEW/SEND file handling.
 */
@Composable
fun PulpApp(
    sharedUri: StateFlow<Uri?> = remember { MutableStateFlow<Uri?>(null) },
    onConsumeUri: () -> Unit = {},
) {
    val context = LocalContext.current
    remember(context) {
        android.util.Log.i(
            "PulpStart",
            "compose_start_ms=${android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()}",
        )
        context
    }
    val graph = remember(context) { PulpGraph.get(context) }
    val initialSettings = remember { graph.settings.snapshot() }
    val settings by graph.settings.settings.collectAsStateWithLifecycle(initialValue = initialSettings)
    val strings = remember(settings.language) { stringsFor(settings.language) }
    val reduceMotion = rememberReduceMotion()
    val direction = if (strings.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val libraryViewModel: LibraryViewModel = viewModel()

    val pendingUri by sharedUri.collectAsStateWithLifecycle()
    LaunchedEffect(pendingUri) {
        val uri = pendingUri
        if (uri != null) {
            libraryViewModel.importUris(listOf(uri))
            onConsumeUri()
        }
    }

    var readerDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
    var readerKind by rememberSaveable { mutableStateOf(DocumentKind.PDF.name) }
    var readerStartPage by rememberSaveable { mutableStateOf(-1) }
    var studyOpen by rememberSaveable { mutableStateOf(false) }
    var studyDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
    var studioOpen by rememberSaveable { mutableStateOf(false) }
    var studioDocumentId by rememberSaveable { mutableStateOf<String?>(null) }
    var backupOpen by rememberSaveable { mutableStateOf(false) }
    val kindByDocument = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        val elapsed = android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()
        android.util.Log.i("PulpStart", "first_frame_ms=$elapsed")
    }
    LaunchedEffect(settings.backupFrequency) {
        withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                dev.pumpkinlabs.pulp.core.data.backup.BackupScheduler.apply(context, settings.backupFrequency)
            }
        }
    }

    CompositionLocalProvider(
        LocalPulpStrings provides strings,
        LocalLayoutDirection provides direction,
        LocalReduceMotion provides reduceMotion,
    ) {
        PulpTheme(darkTheme = settings.dark) {
            Box(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
            SharedTransitionLayout {
                AnimatedContent(
                    targetState = readerDocumentId,
                    transitionSpec = {
                        (fadeIn(tween(260)) + scaleIn(initialScale = 0.985f)) togetherWith fadeOut(tween(170))
                    },
                    label = "pulp-screen",
                ) { docId ->
                    if (docId == null) {
                        LibraryScreen(
                            onOpenBook = { book, startPage ->
                                val kind = ReflowFormats.kindFor(book.mimeType)
                                if (kind == DocumentKind.PDF) {
                                    ReaderViewModel.markOpenRequested()
                                    graph.prefetcher.prefetch(book)
                                }
                                kindByDocument[book.id] = kind.name
                                readerKind = kind.name
                                readerStartPage = startPage ?: -1
                                readerDocumentId = book.id
                            },
                            onOpenStudy = {
                                studyDocumentId = null
                                studyOpen = true
                            },
                            onOpenBackup = { backupOpen = true },
                            viewModel = libraryViewModel,
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this@AnimatedContent,
                        )
                    } else {
                        // Each reader visit owns its view model store so the PDF session, page cache
                        // and annotation history are released as soon as the reader leaves the screen.
                        val app = context.applicationContext as Application
                        val readerOwner = remember(docId) { ReaderOwner(app) }
                        DisposableEffect(readerOwner) {
                            onDispose { readerOwner.viewModelStore.clear() }
                        }
                        val kind = kindByDocument[docId] ?: readerKind
                        CompositionLocalProvider(LocalViewModelStoreOwner provides readerOwner) {
                            when (kind) {
                                DocumentKind.REFLOW.name -> ReflowScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                    initialChapter = readerStartPage.takeIf { it >= 0 },
                                )
                                DocumentKind.SHEET.name -> SheetScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                    initialSheet = readerStartPage.takeIf { it >= 0 },
                                )
                                DocumentKind.SLIDES.name -> SlidesScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                    initialSlide = readerStartPage.takeIf { it >= 0 },
                                )
                                DocumentKind.IMAGE.name -> ImageScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                )
                                DocumentKind.COMIC.name -> ComicScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                )
                                DocumentKind.MEDIA.name -> MediaScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                )
                                DocumentKind.SUBTITLE.name -> SubtitleScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                )
                                DocumentKind.CODE.name -> CodeScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                )
                                DocumentKind.ARCHIVE.name -> ArchiveScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                    onOpenDocument = { document ->
                                        val innerKind = ReflowFormats.kindFor(document.mimeType).name
                                        kindByDocument[document.id] = innerKind
                                        readerKind = innerKind
                                        readerDocumentId = document.id
                                    },
                                )
                                else -> ReaderScreen(
                                    documentId = docId,
                                    onBack = { readerDocumentId = null },
                                    initialPage = readerStartPage.takeIf { it >= 0 },
                                    onOpenStudy = {
                                        studyDocumentId = docId
                                        studyOpen = true
                                    },
                                    onOpenStudio = {
                                        studioDocumentId = docId
                                        studioOpen = true
                                    },
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = this@AnimatedContent,
                                )
                            }
                        }
                    }
                }
            }
            if (studyOpen) {
                StudyScreen(documentId = studyDocumentId, onBack = { studyOpen = false })
            }
            if (studioOpen) {
                val studioId = studioDocumentId
                if (studioId != null) {
                    StudioScreen(documentId = studioId, onBack = { studioOpen = false })
                }
            }
            if (backupOpen) {
                BackupScreen(onBack = { backupOpen = false })
            }
            }
        }
    }
}

/** View-model store scoped to one reader visit; cleared when the reader leaves composition. */
private class ReaderOwner(app: Application) : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
    override val viewModelStore: ViewModelStore = ViewModelStore()
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory =
        ViewModelProvider.AndroidViewModelFactory.getInstance(app)
    override val defaultViewModelCreationExtras: CreationExtras =
        MutableCreationExtras().apply {
            set(ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY, app)
        }
}
