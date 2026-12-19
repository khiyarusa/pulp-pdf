package dev.pumpkinlabs.pulp.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.pumpkinlabs.pulp.core.common.annotation.ColorPalette
import dev.pumpkinlabs.pulp.core.common.annotation.SizeControl
import dev.pumpkinlabs.pulp.core.common.annotation.ToolDockConfig
import dev.pumpkinlabs.pulp.core.common.annotation.ToolStylePolicy
import dev.pumpkinlabs.pulp.core.common.model.AnnotationPresets
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationMode
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.export.ExportKind
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.PdfSearchHit
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.Tool
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.ui.components.ColorDot
import dev.pumpkinlabs.pulp.core.ui.components.PulpMark
import dev.pumpkinlabs.pulp.core.ui.components.PulpBottomSheet
import dev.pumpkinlabs.pulp.core.ui.components.PulpSkeleton
import dev.pumpkinlabs.pulp.core.ui.components.SaveIndicatorBadge
import dev.pumpkinlabs.pulp.core.ui.components.rememberPulpPulseAlpha
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.toolName
import dev.pumpkinlabs.pulp.core.ui.theme.PulpTokens
import dev.pumpkinlabs.pulp.core.ui.theme.readingBackgroundColor
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import dev.pumpkinlabs.pulp.feature.reader.ui.AnnotationDialogHost
import dev.pumpkinlabs.pulp.feature.reader.ui.DisplaySheet
import dev.pumpkinlabs.pulp.feature.reader.ui.ExportSheet
import dev.pumpkinlabs.pulp.feature.reader.ui.FlashcardDialog
import dev.pumpkinlabs.pulp.feature.reader.ui.GoToPageSheet
import dev.pumpkinlabs.pulp.feature.reader.ui.NoteEditorDialog
import dev.pumpkinlabs.pulp.feature.reader.ui.OutlineSheet
import dev.pumpkinlabs.pulp.feature.reader.ui.ReaderSheet
import dev.pumpkinlabs.pulp.feature.reader.ui.SearchSheet
import dev.pumpkinlabs.pulp.feature.reader.ui.SignatureDialog
import dev.pumpkinlabs.pulp.feature.reader.ui.StyleSheet
import dev.pumpkinlabs.pulp.feature.reader.ui.StudySheet
import dev.pumpkinlabs.pulp.feature.reader.view.AnnotationOverlayView
import dev.pumpkinlabs.pulp.feature.reader.view.ReaderPageView
import kotlinx.coroutines.launch
import java.util.UUID

private enum class ExportTarget { FLATTENED, SEARCHABLE }

private data class NoteDialogState(val title: String, val body: String, val pageIndex: Int?, val fromSelection: Boolean)

@Composable
fun ReaderScreen(
    documentId: String,
    onBack: () -> Unit,
    onOpenStudio: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialPage: Int? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: ReaderViewModel = viewModel(
        key = "reader-$documentId-${initialPage ?: -1}",
        factory = ReaderViewModel.factory(app, documentId, initialPage),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val annotations by vm.annotations.collectAsStateWithLifecycle()
    val session by vm.sessionFlow.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val readerPrefs = state.preferences.reader
    val quickTools = remember(readerPrefs.quickTools) { ToolDockConfig.resolve(readerPrefs.quickTools) }
    val selectedAnnotations = remember(annotations, state.selectedIds) {
        if (state.selectedIds.isEmpty()) emptyList() else annotations.filter { it.id in state.selectedIds }
    }
    val background = readingBackgroundColor(readerPrefs.readingTheme.name, readerPrefs.customBackgroundArgb)

    var readerView by remember { mutableStateOf<ReaderPageView?>(null) }
    var overlayView by remember { mutableStateOf<AnnotationOverlayView?>(null) }
    var chromeVisible by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<ReaderSheet?>(null) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var externalLinkUri by remember { mutableStateOf<String?>(null) }
    var lastOutcome by remember { mutableStateOf<ExportOutcome?>(null) }
    var pendingPdfExport by remember { mutableStateOf(ExportTarget.FLATTENED) }
    var pendingProjectIncludeDocuments by remember { mutableStateOf(false) }
    var noteDialog by remember { mutableStateOf<NoteDialogState?>(null) }
    var flashcardDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var showToolPicker by remember { mutableStateOf(false) }
    var corruptBannerVisible by remember { mutableStateOf(true) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current

    // ---------------- Activity/window behaviors ----------------
    DisposableEffect(readerPrefs.keepScreenOn, state.loadState) {
        val window = activity?.window
        val hadFlag = window?.attributes?.flags?.and(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        if (window != null && state.loadState == ReaderLoadState.READY && readerPrefs.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (window != null && !hadFlag) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(readerPrefs.lockOrientation, state.loadState) {
        val act = activity
        if (act != null && state.loadState == ReaderLoadState.READY) {
            if (readerPrefs.lockOrientation) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            } else if (act.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LOCKED) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        onDispose {
            if (act != null && act.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LOCKED) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    DisposableEffect(readerPrefs.brightness, state.loadState) {
        val window = activity?.window
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = if (state.loadState == ReaderLoadState.READY && readerPrefs.brightness in 0.01f..1f) readerPrefs.brightness else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attrs
        }
        onDispose {
            val w = activity?.window
            if (w != null) {
                val attrs = w.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = attrs
            }
        }
    }

    val immersive = state.loadState == ReaderLoadState.READY && ((state.mode == AnnotationMode.READING && !chromeVisible && state.textSelection == null) || state.mode == AnnotationMode.PRESENTATION)
    DisposableEffect(immersive, view) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (immersive) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            val w = activity?.window
            if (w != null) WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                scope.launch { vm.flushPending() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // ---------------- Export / image pickers ----------------
    val baseName = remember(state.document?.title) {
        (state.document?.title ?: "document").replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60).ifBlank { "document" }
    }
    val pdfExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            when (pendingPdfExport) {
                ExportTarget.FLATTENED -> vm.exportFlattened(uri)
                ExportTarget.SEARCHABLE -> vm.exportSearchable(uri)
            }
        }
        pendingPdfExport = ExportTarget.FLATTENED
    }
    val textExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) vm.exportText(uri)
    }
    val zipExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportImagesZip(uri)
    }
    val projectExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.exportProjectPackage(uri, pendingProjectIncludeDocuments)
        pendingProjectIncludeDocuments = false
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.addImageFromUri(uri)
    }

    // ---------------- Events ----------------
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is ReaderEvent.Notify -> snackbar.showSnackbar(strings.format(event.message))
                is ReaderEvent.JumpToPage -> {
                    sheet = null
                    readerView?.goToPage(event.pageIndex)
                }
                is ReaderEvent.ConfirmExternalLink -> externalLinkUri = event.uri
                is ReaderEvent.ExportFinished -> {
                    sheet = null
                    lastOutcome = event.outcome
                }
                is ReaderEvent.ExportFailed -> {
                    snackbar.showSnackbar(strings.format(event.message))
                }
            }
        }
    }

    LaunchedEffect(state.mode, state.textSelection, state.polygonActive) {
        if (state.mode != AnnotationMode.READING || state.textSelection != null || state.polygonActive) chromeVisible = true
    }

    LaunchedEffect(session, state.pageCount, readerView) {
        val v = readerView
        val s = session
        if (v != null && s != null && state.loadState == ReaderLoadState.READY) {
            val sizes = vm.getPageSizes()
            if (sizes.isNotEmpty()) {
                v.attachDocument(s, sizes, state.currentPage, state.currentFraction)
            }
        }
    }

    LaunchedEffect(state.loadState) {
        if (state.loadState == ReaderLoadState.PASSWORD_REQUIRED || state.loadState == ReaderLoadState.INVALID_PASSWORD) {
            showPasswordDialog = true
        } else if (state.loadState == ReaderLoadState.LOADING) {
            showPasswordDialog = false
        }
    }

    BackHandler(enabled = state.loadState == ReaderLoadState.READY && (state.mode != AnnotationMode.READING || state.textSelection != null || state.textSelectEnabled)) {
        when {
            state.textSelection != null -> vm.clearTextSelection()
            state.mode == AnnotationMode.READING && state.textSelectEnabled -> vm.toggleTextSelection()
            else -> vm.setReadingMode()
        }
    }

    // ---------------- Root layout ----------------
    Box(modifier = modifier.fillMaxSize().background(background)) {
        if (state.loadState == ReaderLoadState.READY) {
            AndroidView(
                factory = { ctx ->
                    ReaderPageView(ctx).also { v ->
                        v.onTap = { _, _ ->
                            if (vm.state.value.textSelection != null) vm.clearTextSelection() else chromeVisible = !chromeVisible
                        }
                        v.onViewportChanged = { page, fraction, progress -> vm.onViewportChanged(page, fraction, progress) }
                        v.onZoomChanged = { zoom -> vm.onZoomChanged(zoom) }
                        v.onLinkActivated = { link -> vm.onLinkActivated(link) }
                        v.onGeometryChanged = { overlayView?.onReaderGeometryChanged() }
                        readerView = v
                    }
                },
                update = { v ->
                    v.applyPreferences(
                        readerPrefs,
                        isRtl = strings.isRtl(),
                        background = background.toArgb(),
                    )
                    v.acceptInput = state.mode == AnnotationMode.READING && !state.textSelectEnabled && state.textSelection == null
                    v.linksByPage = state.linksByPage
                },
                modifier = Modifier.fillMaxSize(),
            )
            AndroidView(
                factory = { ctx ->
                    AnnotationOverlayView(ctx).also { o ->
                        overlayView = o
                    }
                },
                update = { o ->
                    val r = readerView
                    if (r != null) o.setup(r, vm)
                    o.setDocumentId(documentId)
                    o.setAnnotations(annotations)
                    o.setSelection(state.selectedIds)
                    o.setMode(state.mode, state.activeTool, state.activeStyle, state.mode == AnnotationMode.READING && state.textSelectEnabled)
                    o.setInputOptions(readerPrefs.stylusOnlyDrawing, readerPrefs.palmRejection)
                    o.setTextSelection(state.textSelection)
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Top app bar overlay
            AnimatedVisibility(
                visible = state.mode != AnnotationMode.PRESENTATION && (chromeVisible || state.mode != AnnotationMode.READING),
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 4 },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it / 4 },
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                ReaderTopBar(
                    state = state,
                    onBack = onBack,
                    onGoToPage = { sheet = ReaderSheet.GOTO },
                    onSearch = { sheet = ReaderSheet.SEARCH },
                    onBookmark = { vm.toggleBookmark() },
                    onRetrySave = { vm.retrySave() },
                    moreMenuOpen = moreMenuOpen,
                    onMoreMenuChange = { moreMenuOpen = it },
                    onMenu = { item ->
                        moreMenuOpen = false
                        when (item) {
                            ReaderMenuItem.OUTLINE -> sheet = ReaderSheet.OUTLINE
                            ReaderMenuItem.STUDY -> sheet = ReaderSheet.STUDY
                            ReaderMenuItem.EXPORT -> sheet = ReaderSheet.EXPORT
                            ReaderMenuItem.STUDIO -> onOpenStudio(documentId)
                        }
                    },
                )
            }

            if (state.corruptAnnotationIds.isNotEmpty() && corruptBannerVisible && state.mode != AnnotationMode.PRESENTATION) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 62.dp, start = 12.dp, end = 12.dp)
                        .blockCanvasTouchThrough(),
                ) {
                    Row(modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            str("%1\$d annotation(s) could not be loaded and were left untouched", state.corruptAnnotationIds.size),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { vm.dropCorruptAnnotations(); corruptBannerVisible = false }) { Text(str("Remove")) }
                        IconButton(onClick = { corruptBannerVisible = false }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = str("Close"), modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }
            if (state.recoveredDraft && state.saveState == dev.pumpkinlabs.pulp.core.ui.components.PersistenceUiState.RECOVERED) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 62.dp, start = 12.dp, end = 12.dp)
                        .blockCanvasTouchThrough(),
                ) {
                    Text(
                        str("Recovered unsaved edits from a previous session"),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }

            // Bottom contextual area
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .animateContentSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    state.textSelection != null -> {
                        TextSelectionBar(
                            state = state,
                            onCopy = { vm.copyTextSelection() },
                            onHighlight = { color -> vm.highlightTextSelection(color) },
                            onSnippet = { vm.saveTextSelectionSnippet() },
                            onNote = {
                                val sel = state.textSelection
                                if (sel != null) {
                                    noteDialog = NoteDialogState(
                                        strings.format("Note") + " · " + strings.format("Page %1\$d", sel.pageIndex + 1),
                                        sel.text + "\n\n",
                                        sel.pageIndex,
                                        fromSelection = true,
                                    )
                                }
                            },
                            onFlashcard = {
                                val sel = state.textSelection
                                if (sel != null) flashcardDialog = sel.text.take(1500) to ""
                            },
                            onDefine = {
                                val sel = state.textSelection
                                if (sel != null) openDictionary(context, sel.text) { message -> scope.launch { snackbar.showSnackbar(message) } }
                            },
                            onSpeak = { if (state.ttsSpeaking) vm.stopSpeaking() else vm.speakTextSelection() },
                            onShare = {
                                val sel = state.textSelection
                                if (sel != null) {
                                    shareText(context, sel.text) { message -> scope.launch { snackbar.showSnackbar(message) } }
                                }
                            },
                            onClose = { vm.clearTextSelection() },
                        )
                    }
                    state.mode == AnnotationMode.PRESENTATION -> {
                        PresentationBar(onExit = { vm.setReadingMode() })
                    }
                    !chromeVisible && state.mode == AnnotationMode.READING -> Unit
                    state.mode == AnnotationMode.DRAWING -> {
                        DrawingDock(
                            state = state,
                            quickTools = quickTools,
                            onColor = { argb -> vm.setActiveColor(argb) },
                            onOpenStyle = {
                                overlayView?.cancelActiveGesture()
                                sheet = ReaderSheet.STYLE
                            },
                            onOpenToolPicker = {
                                overlayView?.cancelActiveGesture()
                                showToolPicker = true
                            },
                            onSelectTool = { tool ->
                                overlayView?.cancelActiveGesture()
                                when (tool) {
                                    Tool.IMAGE -> imagePicker.launch("image/*")
                                    Tool.SIGNATURE -> showSignatureDialog = true
                                    else -> vm.selectTool(tool)
                                }
                            },
                            onUndo = { vm.undo() },
                            onRedo = { vm.redo() },
                            onDone = {
                                overlayView?.cancelActiveGesture()
                                vm.setReadingMode()
                            },
                        )
                    }
                    state.mode == AnnotationMode.SELECTION || state.mode == AnnotationMode.EDIT -> {
                        SelectionDock(
                            state = state,
                            selected = selectedAnnotations,
                            onDelete = { vm.deleteSelected() },
                            onDuplicate = { vm.duplicateSelected() },
                            onCopy = { vm.copySelected() },
                            onPaste = { vm.pasteClipboard() },
                            onLock = { vm.toggleLockSelected() },
                            onForward = { vm.bringSelectionForward() },
                            onBackward = { vm.sendSelectionBackward() },
                            onGroup = { vm.groupSelected() },
                            onUngroup = { vm.ungroupSelected() },
                            onRotate = { vm.rotateSelection90() },
                            onStyle = {
                                overlayView?.cancelActiveGesture()
                                sheet = ReaderSheet.STYLE
                            },
                            onDone = {
                                overlayView?.cancelActiveGesture()
                                vm.setReadingMode()
                            },
                        )
                    }
                    else -> {
                        if (chromeVisible) {
                            ReaderZoomPill(vm = vm, readerView = readerView)
                            ReaderDock(
                                state = state,
                                onDisplay = { sheet = ReaderSheet.DISPLAY },
                                onTextSelect = { vm.toggleTextSelection() },
                                onDraw = { vm.enterDrawingMode() },
                                onSelect = { vm.enterSelectionMode() },
                                onPresent = { vm.enterPresentationMode() },
                            )
                        }
                    }
                }
            }

            if (state.exporting) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp),
                ) {
                    Row(modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.inverseOnSurface)
                        Text(str("Exporting…"), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        } else {
            ReaderLoadOverlay(
                state = state,
                onBack = onBack,
                onRetry = { vm.loadDocument(null) },
                onEnterPassword = { showPasswordDialog = true },
            )
        }

        val snackbarBottom = when {
            state.mode == AnnotationMode.PRESENTATION -> 84.dp
            state.textSelection != null -> 148.dp
            state.mode == AnnotationMode.DRAWING || state.mode == AnnotationMode.SELECTION || state.mode == AnnotationMode.EDIT -> 176.dp
            state.mode == AnnotationMode.READING && !chromeVisible -> 16.dp
            else -> 96.dp
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = snackbarBottom),
        )
    }

    // ---------------- Sheets & dialogs ----------------
    when (sheet) {
        ReaderSheet.SEARCH -> SearchSheet(
            search = state.search,
            hasOcrPages = state.ocrPages.isNotEmpty(),
            onQueryChange = { vm.onSearchQueryChanged(it) },
            onSubmit = { query -> vm.submitSearch(query) },
            onSelectResult = { hit ->
                val v = readerView
                sheet = null
                if (v != null) {
                    v.goToPage(hit.pageIndex)
                    vm.onPageJumped(hit.pageIndex)
                    val rects = hit.bounds.chunked(4).mapNotNull { r -> if (r.size == 4) PageBox(r[0], r[1], r[2], r[3]) else null }
                    if (rects.isNotEmpty()) v.setSearchHighlight(hit.pageIndex, rects) else v.clearSearchHighlight()
                }
            },
            onDismiss = {
                sheet = null
                readerView?.clearSearchHighlight()
            },
        )
        ReaderSheet.OUTLINE -> OutlineSheet(
            outline = state.outline,
            onSelect = { page ->
                sheet = null
                readerView?.goToPage(page)
                vm.onPageJumped(page)
            },
            onDismiss = { sheet = null },
        )
        ReaderSheet.GOTO -> GoToPageSheet(
            pageCount = state.pageCount,
            currentPage = state.currentPage,
            onGo = { page ->
                sheet = null
                readerView?.goToPage(page)
                vm.onPageJumped(page)
            },
            onDismiss = { sheet = null },
        )
        ReaderSheet.DISPLAY -> DisplaySheet(
            prefs = readerPrefs,
            onUpdate = { transform -> vm.updateReaderPreferences(transform) },
            onDismiss = { sheet = null },
        )
        ReaderSheet.EXPORT -> ExportSheet(
            exporting = state.exporting,
            hasOcrPages = state.ocrPages.isNotEmpty(),
            onFlattened = { pendingPdfExport = ExportTarget.FLATTENED; pdfExportLauncher.launch("$baseName-annotated.pdf") },
            onSearchable = { pendingPdfExport = ExportTarget.SEARCHABLE; pdfExportLauncher.launch("$baseName-searchable.pdf") },
            onText = { textExportLauncher.launch("$baseName.txt") },
            onImages = { zipExportLauncher.launch("$baseName-images.zip") },
            onProject = { includeDocs ->
                pendingProjectIncludeDocuments = includeDocs
                projectExportLauncher.launch("$baseName-pulp-project.pulpbackup")
            },
            onDismiss = { sheet = null },
        )
        ReaderSheet.STUDY -> StudySheet(
            state = state,
            onDismiss = { sheet = null },
            onJumpToPage = { page ->
                sheet = null
                readerView?.goToPage(page)
                vm.onPageJumped(page)
            },
            onAddNote = {
                sheet = null
                noteDialog = NoteDialogState("", "", state.currentPage, fromSelection = false)
            },
            onDeleteNote = { vm.deleteNote(it) },
            onAddFlashcard = {
                sheet = null
                flashcardDialog = "" to ""
            },
            onDeleteFlashcard = { vm.deleteFlashcard(it) },
            onDeleteBookmark = { vm.removeBookmark(it) },
            onToggleBookmark = { vm.toggleBookmark() },
            onToggleImportant = { vm.toggleImportantPage() },
            onDeleteHighlight = { vm.deleteAnnotationId(it) },
            onStopSpeech = { vm.stopSpeaking() },
            onRateChange = { vm.setTtsRate(it) },
        )
        ReaderSheet.STYLE -> StyleSheet(
            state = state,
            selectedAnnotations = selectedAnnotations,
            onColor = { argb ->
                if (state.mode != AnnotationMode.DRAWING && state.selectedIds.isNotEmpty()) {
                    vm.applyStyleToSelection { it.copy(colorArgb = argb) }
                } else {
                    vm.setActiveColor(argb)
                }
            },
            onToggleFavorite = { vm.toggleFavoriteColor(it) },
            onAutoColor = { vm.pickAutoColor() },
            onApply = { transform ->
                if (state.mode != AnnotationMode.DRAWING && state.selectedIds.isNotEmpty()) {
                    vm.applyStyleToSelection(transform)
                } else {
                    vm.updateActiveStyle(transform)
                }
            },
            onDismiss = { sheet = null },
        )
        null -> Unit
    }

    if (showToolPicker) {
        ToolPickerSheet(
            activeTool = state.activeTool,
            onSelect = { tool ->
                showToolPicker = false
                overlayView?.cancelActiveGesture()
                when (tool) {
                    Tool.IMAGE -> imagePicker.launch("image/*")
                    Tool.SIGNATURE -> showSignatureDialog = true
                    else -> vm.selectTool(tool)
                }
            },
            onDismiss = { showToolPicker = false },
        )
    }

    state.dialogRequest?.let { request ->
        AnnotationDialogHost(
            request = request,
            onDismiss = { vm.dismissDialogRequest() },
            onSticky = { vm.confirmStickyDialog(it) },
            onTextBox = { vm.confirmTextBoxDialog(it) },
            onStamp = { vm.confirmStampDialog(it) },
        )
    }

    noteDialog?.let { dialog ->
        NoteEditorDialog(
            initialTitle = dialog.title,
            initialBody = dialog.body,
            pageIndex = dialog.pageIndex,
            onSave = { title, body ->
                noteDialog = null
                val page = dialog.pageIndex
                if (dialog.fromSelection && page != null) {
                    vm.saveNoteFromSelection(title.ifBlank { "Note" }, body, page)
                } else {
                    vm.saveNote(StudyNote(id = UUID.randomUUID().toString(), documentId = documentId, pageIndex = page, title = title.ifBlank { "Untitled note" }, body = body))
                }
            },
            onDismiss = { noteDialog = null },
        )
    }

    flashcardDialog?.let { (front, back) ->
        FlashcardDialog(
            initialFront = front,
            initialBack = back,
            onSave = { f, b ->
                flashcardDialog = null
                val page = state.textSelection?.pageIndex ?: state.currentPage
                vm.saveFlashcard(f, b, pageIndex = page)
                vm.clearTextSelection()
            },
            onDismiss = { flashcardDialog = null },
        )
    }

    if (showSignatureDialog) {
        SignatureDialog(
            onUse = { bytes, w, h ->
                showSignatureDialog = false
                vm.addSignature(bytes, w, h)
            },
            onDismiss = { showSignatureDialog = false },
        )
    }

    if (showPasswordDialog && (state.loadState == ReaderLoadState.PASSWORD_REQUIRED || state.loadState == ReaderLoadState.INVALID_PASSWORD)) {
        PasswordPromptDialog(
            wrong = state.loadState == ReaderLoadState.INVALID_PASSWORD,
            onSubmit = { password -> showPasswordDialog = false; vm.submitPassword(password) },
            onDismiss = { showPasswordDialog = false },
        )
    }

    externalLinkUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { externalLinkUri = null },
            title = { Text(str("External link")) },
            text = { Text(str("Open this link outside Pulp?") + "\n\n" + uri) },
            confirmButton = {
                TextButton(onClick = {
                    externalLinkUri = null
                    vm.openExternalLinkConfirmed(uri)
                }) { Text(str("Open")) }
            },
            dismissButton = { TextButton(onClick = { externalLinkUri = null }) { Text(str("Cancel")) } },
        )
    }

    lastOutcome?.let { outcome ->
        if (outcome.warnings.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { lastOutcome = null },
                title = { Text(str("Export complete")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(str("Page count") + ": ${outcome.pageCount}")
                        if (outcome.byteCount > 0) Text(str("Size") + ": ${Formats.bytes(outcome.byteCount)}")
                        outcome.warnings.forEach { w -> Text(w, style = MaterialTheme.typography.bodySmall) }
                    }
                },
                confirmButton = { TextButton(onClick = { lastOutcome = null }) { Text(str("OK")) } },
            )
        } else {
            val completeMessage = str("Export complete")
            LaunchedEffect(outcome) {
                snackbar.showSnackbar(completeMessage)
                lastOutcome = null
            }
        }
    }
}

private enum class ReaderMenuItem { OUTLINE, STUDY, EXPORT, STUDIO }

@Composable
private fun ReaderZoomPill(vm: ReaderViewModel, readerView: ReaderPageView?) {
    // Collecting here (instead of reading zoom from ReaderUiState) means pinch/double-tap zoom
    // only recomposes this tiny pill, never the whole reader screen or its Android views.
    val zoomPercent by vm.zoomPercent.collectAsStateWithLifecycle()
    if (zoomPercent == 100) return
    Row(
        modifier = Modifier.navigationBarsPadding().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
            tonalElevation = 3.dp,
            shadowElevation = 4.dp,
            modifier = Modifier.blockCanvasTouchThrough(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                IconButton(onClick = { readerView?.zoomOut() }) { Icon(Icons.Outlined.ZoomOut, contentDescription = str("Zoom out")) }
                Text("$zoomPercent%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp))
                IconButton(onClick = { readerView?.zoomIn() }) { Icon(Icons.Outlined.ZoomIn, contentDescription = str("Zoom in")) }
                IconButton(onClick = { readerView?.resetZoom() }) { Icon(Icons.Outlined.FitScreen, contentDescription = str("Reset zoom")) }
            }
        }
    }
}

@Composable
private fun ReaderTopBar(
    state: ReaderUiState,
    onBack: () -> Unit,
    onGoToPage: () -> Unit,
    onSearch: () -> Unit,
    onBookmark: () -> Unit,
    onRetrySave: () -> Unit,
    moreMenuOpen: Boolean,
    onMoreMenuChange: (Boolean) -> Unit,
    onMenu: (ReaderMenuItem) -> Unit,
) {
    val isBookmarked = state.bookmarks.any { it.pageIndex == state.currentPage && it.kind == dev.pumpkinlabs.pulp.core.common.model.BookmarkKind.BOOKMARK }
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().blockCanvasTouchThrough(),
    ) {
        Row(
            modifier = Modifier
                .statusBarsPadding()
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = str("Back")) }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onGoToPage)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Text(
                    state.document?.title ?: str("Pulp"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    str("Page %1\$d of %2\$d", state.currentPage + 1, state.pageCount.coerceAtLeast(1)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            SaveIndicatorBadge(
                state = state.saveState,
                onClick = if (state.saveState == dev.pumpkinlabs.pulp.core.ui.components.PersistenceUiState.ERROR) onRetrySave else null,
            )
            IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, contentDescription = str("Search")) }
            IconButton(onClick = onBookmark) {
                Icon(if (isBookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, contentDescription = if (isBookmarked) str("Remove bookmark") else str("Add bookmark"), tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            Box {
                IconButton(onClick = { onMoreMenuChange(true) }) { Icon(Icons.Outlined.MoreVert, contentDescription = str("More")) }
                DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { onMoreMenuChange(false) }) {
                    DropdownMenuItem(text = { Text(str("Outline")) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.List, contentDescription = null) }, onClick = { onMenu(ReaderMenuItem.OUTLINE) })
                    DropdownMenuItem(text = { Text(str("Study")) }, leadingIcon = { Icon(Icons.Outlined.Description, contentDescription = null) }, onClick = { onMenu(ReaderMenuItem.STUDY) })
                    DropdownMenuItem(text = { Text(str("Page editor & forms")) }, leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) }, onClick = { onMenu(ReaderMenuItem.STUDIO) })
                    DropdownMenuItem(text = { Text(str("Export document")) }, leadingIcon = { Icon(Icons.Outlined.AddBox, contentDescription = null) }, onClick = { onMenu(ReaderMenuItem.EXPORT) })
                }
            }
        }
    }
}

@Composable
private fun ReaderLoadOverlay(
    state: ReaderUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onEnterPassword: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = str("Back")) }
                Text(str("Pulp"), style = MaterialTheme.typography.titleMedium)
            }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (state.loadState) {
                    ReaderLoadState.LOADING -> {
                        val pulse = rememberPulpPulseAlpha()
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            PulpMark(size = 46.dp)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    state.document?.title ?: str("Pulp"),
                                    style = MaterialTheme.typography.titleLarge,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    str("Loading…"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 1.dp,
                                shadowElevation = 6.dp,
                                modifier = Modifier.widthIn(max = 250.dp).fillMaxWidth().height(280.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(11.dp),
                                ) {
                                    PulpSkeleton(Modifier.fillMaxWidth(0.62f).height(17.dp), pulse, RoundedCornerShape(6.dp))
                                    PulpSkeleton(Modifier.fillMaxWidth().height(11.dp), pulse, RoundedCornerShape(5.dp))
                                    PulpSkeleton(Modifier.fillMaxWidth(0.92f).height(11.dp), pulse, RoundedCornerShape(5.dp))
                                    PulpSkeleton(Modifier.fillMaxWidth(0.78f).height(11.dp), pulse, RoundedCornerShape(5.dp))
                                    Spacer(Modifier.height(4.dp))
                                    PulpSkeleton(Modifier.fillMaxWidth(0.55f).height(17.dp), pulse, RoundedCornerShape(6.dp))
                                    PulpSkeleton(Modifier.fillMaxWidth().height(11.dp), pulse, RoundedCornerShape(5.dp))
                                    PulpSkeleton(Modifier.fillMaxWidth(0.88f).height(11.dp), pulse, RoundedCornerShape(5.dp))
                                    PulpSkeleton(Modifier.fillMaxWidth(0.7f).height(11.dp), pulse, RoundedCornerShape(5.dp))
                                }
                            }
                        }
                    }
                    ReaderLoadState.PASSWORD_REQUIRED, ReaderLoadState.INVALID_PASSWORD -> Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PulpMark(size = 52.dp)
                        Text(str("This PDF is password protected"), style = MaterialTheme.typography.titleLarge)
                        Text(if (state.loadState == ReaderLoadState.INVALID_PASSWORD) str("The password is incorrect") else str("Enter password"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = onEnterPassword) { Text(str("Unlock")) }
                    }
                    ReaderLoadState.ERROR -> Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(46.dp))
                        Text(str("This document could not be opened"), style = MaterialTheme.typography.titleLarge)
                        Text(state.errorMessage ?: str("Unknown error"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = onBack) { Text(str("Back")) }
                            Button(onClick = onRetry) { Text(str("Retry")) }
                        }
                    }
                    ReaderLoadState.READY -> Unit
                }
            }
        }
    }
}

@Composable
private fun PasswordPromptDialog(wrong: Boolean, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("This PDF is password protected")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (wrong) str("The password is incorrect") else str("Enter password"), color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(str("Password")) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (password.isNotEmpty()) onSubmit(password) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(password) }, enabled = password.isNotEmpty()) { Text(str("Unlock")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}

// -------------------------------------------------------------------------------------------
// Docks and bars
// -------------------------------------------------------------------------------------------

@Composable
private fun DockButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(62.dp),
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    val fg = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)
        tint != null -> tint
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun ReaderDock(state: ReaderUiState, onDisplay: () -> Unit, onTextSelect: () -> Unit, onDraw: () -> Unit, onSelect: () -> Unit, onPresent: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .fillMaxWidth()
            .blockCanvasTouchThrough(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockButton(Icons.Outlined.Tune, str("Display"), onDisplay, modifier = Modifier.weight(1f))
            DockButton(Icons.Outlined.TextFields, str("Text"), onTextSelect, modifier = Modifier.weight(1f), selected = state.textSelectEnabled)
            DockButton(Icons.Outlined.Edit, str("Annotate"), onDraw, modifier = Modifier.weight(1f))
            DockButton(Icons.Outlined.SelectAll, str("Select"), onSelect, modifier = Modifier.weight(1f))
            DockButton(Icons.Outlined.NearMe, str("Present"), onPresent, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun toolLabel(tool: Tool): String = toolName(tool)

private fun toolIcon(tool: Tool): ImageVector = when (tool) {
    Tool.BALLPOINT, Tool.FINE_PEN, Tool.INK_PEN, Tool.PENCIL, Tool.CALLIGRAPHY_PEN, Tool.CHARCOAL -> Icons.Outlined.Edit
    Tool.BRUSH, Tool.MARKER, Tool.SOFT_BRUSH, Tool.CHISEL_MARKER, Tool.HIGHLIGHTER,
    Tool.HIGHLIGHTER_FREEFORM, Tool.PASTEL_HIGHLIGHTER, Tool.SPRAY -> Icons.Outlined.Style
    Tool.HIGHLIGHTER_TEXT, Tool.TEXT_BOX -> Icons.Outlined.TextFields
    Tool.ERASER_STROKE, Tool.ERASER_PIXEL -> Icons.Outlined.DeleteSweep
    Tool.STICKY_NOTE, Tool.IMAGE, Tool.STAMP -> Icons.Outlined.AddBox
    Tool.SIGNATURE -> Icons.Outlined.Edit
    Tool.LASER_POINTER -> Icons.Outlined.NearMe
    else -> Icons.Outlined.Category
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolPickerSheet(activeTool: Tool?, onSelect: (Tool) -> Unit, onDismiss: () -> Unit) {
    PulpBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(str("Choose a tool"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(str("Done"), fontWeight = FontWeight.SemiBold) }
            }
            Spacer(Modifier.height(6.dp))
            ToolStylePolicy.TOOL_GROUPS.forEach { (groupKey, tools) ->
                Text(
                    str(groupKey),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tools.forEach { tool ->
                        val selected = tool == activeTool
                        val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                        val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = bg,
                            contentColor = fg,
                            modifier = Modifier
                                .width(92.dp)
                                .heightIn(min = 66.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelect(tool) },
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(toolIcon(tool), contentDescription = null, tint = if (selected) MaterialTheme.colorScheme.primary else fg, modifier = Modifier.size(22.dp))
                                Text(
                                    toolLabel(tool),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fg,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DrawingDock(
    state: ReaderUiState,
    quickTools: List<Tool>,
    onColor: (Long) -> Unit,
    onOpenStyle: () -> Unit,
    onOpenToolPicker: () -> Unit,
    onSelectTool: (Tool) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDone: () -> Unit,
) {
    val activeTool = state.activeTool ?: Tool.BALLPOINT
    val control = ToolStylePolicy.sizeControl(activeTool)
    val sizeText = when (control) {
        SizeControl.FONT_SIZE -> "%.1f".format(java.util.Locale.US, state.activeStyle.fontSizePt) + " pt"
        SizeControl.STROKE_WIDTH -> "%.1f".format(java.util.Locale.US, state.activeStyle.widthPt) + " pt"
        SizeControl.NONE -> str("Style")
    }
    val activeColor = Color(state.activeStyle.colorArgb.toInt())
    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth().blockCanvasTouchThrough(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 8.dp)) {
            if (state.polygonActive) {
                Text(
                    str("Tap to add points · double-tap to finish"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp),
                )
            } else if (activeTool == Tool.HIGHLIGHTER_TEXT) {
                Text(
                    str("Tap or drag over text to highlight it"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Active tool chip is always visible and opens the grouped tool picker.
                    Row(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable(onClick = onOpenToolPicker)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(toolIcon(activeTool), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                        Text(toolLabel(activeTool), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1)
                    }
                    // Color swatch opens the unified settings sheet.
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenStyle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(activeColor)
                                .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                        )
                    }
                    // Clearly visible brush-size control with live preview; opens the settings sheet.
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpenStyle),
                    ) {
                        Row(
                            modifier = Modifier.heightIn(min = 44.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Canvas(modifier = Modifier.size(22.dp)) {
                                val strokeWidth = when (control) {
                                    SizeControl.FONT_SIZE -> (state.activeStyle.fontSizePt * 0.45f)
                                    else -> (state.activeStyle.widthPt * 0.5f)
                                }.coerceIn(1.4f, 9f)
                                drawLine(
                                    color = activeColor,
                                    start = Offset(2f, size.height / 2f),
                                    end = Offset(size.width - 2f, size.height / 2f),
                                    strokeWidth = strokeWidth,
                                    cap = StrokeCap.Round,
                                )
                            }
                            Text(
                                if (control == SizeControl.FONT_SIZE) "Aa $sizeText" else sizeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
                IconButton(onClick = onUndo, enabled = state.canUndo, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = str("Undo"))
                }
                IconButton(onClick = onRedo, enabled = state.canRedo, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = str("Redo"))
                }
                IconButton(onClick = onDone, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Outlined.Check, contentDescription = str("Done"), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                QuickToolChip(str("All tools"), Icons.Outlined.Category, selected = false, onClick = onOpenToolPicker)
                quickTools.forEach { tool ->
                    QuickToolChip(toolLabel(tool), toolIcon(tool), selected = activeTool == tool, onClick = { onSelectTool(tool) })
                }
            }
        }
    }
}

@Composable
private fun QuickToolChip(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .widthIn(min = 58.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SelectionDock(
    state: ReaderUiState,
    selected: List<Annotation>,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onLock: () -> Unit,
    onForward: () -> Unit,
    onBackward: () -> Unit,
    onGroup: () -> Unit,
    onUngroup: () -> Unit,
    onRotate: () -> Unit,
    onStyle: () -> Unit,
    onDone: () -> Unit,
) {
    val hasSelection = state.selectedIds.isNotEmpty()
    var moreOpen by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth().blockCanvasTouchThrough(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 8.dp)) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (hasSelection) str("%1\$d selected", state.selectedIds.size) else str("Select objects"),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        if (hasSelection) str("Drag to move · tap empty space to deselect") else str("Tap an object or drag around objects to select"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
                IconButton(onClick = onStyle, enabled = hasSelection) {
                    Icon(Icons.Outlined.Style, contentDescription = str("Style"), tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onDone) { Icon(Icons.Outlined.Check, contentDescription = str("Done"), tint = MaterialTheme.colorScheme.primary) }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DockButton(Icons.Outlined.DeleteOutline, str("Delete"), onDelete, enabled = hasSelection)
                DockButton(Icons.Outlined.AddBox, str("Duplicate"), onDuplicate, enabled = hasSelection)
                DockButton(Icons.Outlined.ContentCopy, str("Copy"), onCopy, enabled = hasSelection)
                DockButton(Icons.Outlined.ContentPaste, str("Paste"), onPaste, enabled = state.clipboardCount > 0)
                val allLocked = hasSelection && selected.isNotEmpty() && selected.all { it.locked }
                DockButton(if (allLocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock, if (allLocked) str("Unlock") else str("Lock"), onLock, enabled = hasSelection)
                Box {
                    DockButton(Icons.Outlined.MoreVert, str("More"), onClick = { moreOpen = true }, enabled = hasSelection)
                    DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(str("Bring forward")) },
                            leadingIcon = { Icon(Icons.Outlined.ArrowUpward, contentDescription = null) },
                            enabled = hasSelection,
                            onClick = { moreOpen = false; onForward() },
                        )
                        DropdownMenuItem(
                            text = { Text(str("Send backward")) },
                            leadingIcon = { Icon(Icons.Outlined.ArrowDownward, contentDescription = null) },
                            enabled = hasSelection,
                            onClick = { moreOpen = false; onBackward() },
                        )
                        DropdownMenuItem(
                            text = { Text(str("Group")) },
                            leadingIcon = { Icon(Icons.Outlined.Group, contentDescription = null) },
                            enabled = state.selectedIds.size > 1,
                            onClick = { moreOpen = false; onGroup() },
                        )
                        DropdownMenuItem(
                            text = { Text(str("Ungroup")) },
                            leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null) },
                            enabled = hasSelection,
                            onClick = { moreOpen = false; onUngroup() },
                        )
                        DropdownMenuItem(
                            text = { Text(str("Rotate 90°")) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = null) },
                            enabled = hasSelection,
                            onClick = { moreOpen = false; onRotate() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PresentationBar(onExit: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 6.dp,
        modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp, start = 16.dp, end = 16.dp).blockCanvasTouchThrough(),
    ) {
        Row(modifier = Modifier.padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.NearMe, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(str("Laser pointer active — drag to point. It is never saved."), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f, fill = false))
            TextButton(onClick = onExit) { Text(str("Done"), color = MaterialTheme.colorScheme.inverseOnSurface) }
        }
    }
}

@Composable
private fun TextSelectionBar(
    state: ReaderUiState,
    onCopy: () -> Unit,
    onHighlight: (Long?) -> Unit,
    onSnippet: () -> Unit,
    onNote: () -> Unit,
    onFlashcard: () -> Unit,
    onDefine: () -> Unit,
    onSpeak: () -> Unit,
    onShare: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth().blockCanvasTouchThrough(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 8.dp)) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "\"${state.textSelection?.text.orEmpty().replace(Regex("\\s+"), " ").take(70)}\"",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = str("Close")) }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                Text(
                    str("Highlight"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 2.dp),
                )
                ColorPalette.highlighterColors.forEach { swatch ->
                    ColorDot(
                        color = Color(swatch.argb.toInt()),
                        selected = false,
                        onClick = { onHighlight(swatch.argb) },
                        size = 24.dp,
                        label = str(swatch.name),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DockButton(Icons.Outlined.ContentCopy, str("Copy"), onCopy)
                DockButton(Icons.Outlined.Share, str("Share"), onShare)
                DockButton(Icons.Outlined.Style, str("Highlight"), { onHighlight(null) })
                DockButton(Icons.Outlined.BookmarkAdd, str("Save snippet"), onSnippet)
                DockButton(Icons.Outlined.Add, str("Add note"), onNote)
                DockButton(Icons.Outlined.AddBox, str("Create flashcard"), onFlashcard)
                DockButton(Icons.Outlined.Search, str("Define"), onDefine)
                DockButton(if (state.ttsSpeaking) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp, if (state.ttsSpeaking) str("Stop reading") else str("Read aloud"), onSpeak)
            }
        }
    }
}

/**
 * Claims pointer hit-testing for a Compose chrome surface so touches on its non-interactive
 * areas cannot fall through to full-screen AndroidViews beneath it.
 *
 * Deliberately does NOT consume events. A parent that consumes at the Main pass runs after a
 * child button's Main pass but before the child's Final-pass cancellation check, which cancels
 * tap/drag gestures. Merely being a hit-testable PointerInput node on the topmost Compose sibling
 * is sufficient to exclude the AndroidView sibling from the hit path while letting child buttons
 * and sliders consume their own events normally.
 */
internal fun Modifier.blockCanvasTouchThrough(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent()
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun shareText(context: Context, text: String, onError: (String) -> Unit) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    try {
        context.startActivity(Intent.createChooser(intent, text.take(40)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        onError("No app can share this text")
    }
}

private fun openDictionary(context: Context, text: String, onError: (String) -> Unit) {
    val intent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        val chooser = Intent.createChooser(intent, text.take(40)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    } catch (e: Exception) {
        onError("No dictionary or text-action app is installed")
    }
}
