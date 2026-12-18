package dev.pumpkinlabs.pulp.feature.studio.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PostAdd
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.export.NormalizedRect
import dev.pumpkinlabs.pulp.core.common.export.OverlayAnchor
import dev.pumpkinlabs.pulp.core.common.export.PagePlanEditor
import dev.pumpkinlabs.pulp.core.common.export.TextOverlaySpec
import dev.pumpkinlabs.pulp.core.ui.components.ConfirmDialog
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PulpBottomSheet
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.components.TextInputDialog
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import java.util.Locale

@Composable
fun PageStudioScreen(documentId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: PageStudioViewModel = viewModel(key = "studio-$documentId", factory = PageStudioViewModel.factory(app, documentId))
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var exportSelectedOnly by remember { mutableStateOf(false) }
    var showBlankDialog by remember { mutableStateOf(false) }
    var showCropDialog by remember { mutableStateOf(false) }
    var decorationDraft by remember { mutableStateOf<Pair<OverlayAnchor, String>?>(null) }
    var deletePending by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.export(uri, exportSelectedOnly)
        exportSelectedOnly = false
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.inspectExternalPdf(uri)
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.addImages(uris)
    }

    LaunchedEffect(Unit) {
        vm.events.collect { snackbar.showSnackbar(it) }
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PulpTopBar(
                title = str("Page Studio"),
                subtitle = state.document?.title,
                onBack = onBack,
                actions = {
                    IconButton(onClick = { vm.undoPlan() }, enabled = state.undoPlan != null) { Icon(Icons.Outlined.Undo, contentDescription = str("Undo")) }
                    IconButton(onClick = {
                        if (state.selected.isNotEmpty()) {
                            exportSelectedOnly = true
                            exportLauncher.launch("${safeName(state.document?.title)}-selected-pages.pdf")
                        } else {
                            exportSelectedOnly = false
                            exportLauncher.launch("${safeName(state.document?.title)}-edited.pdf")
                        }
                    }, enabled = state.plan != null && !state.exporting) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = str("Export"), tint = MaterialTheme.colorScheme.primary)
                    }
                },
            )
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.passwordRequired -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(str("This PDF is password protected"), style = MaterialTheme.typography.titleLarge)
                    if (state.wrongPassword) Text(str("The password is incorrect"), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                    PasswordUnlockForm(onSubmit = { vm.submitPassword(it) })
                }
                state.error != null -> EmptyState(Icons.Outlined.Edit, str("This document could not be opened"), state.error ?: "", modifier = Modifier.fillMaxSize())
                state.plan != null -> {
                    val plan = state.plan!!
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    str("%1\$d pages", plan.pageCount) + if (state.selected.isNotEmpty()) " · " + str("%1\$d selected", state.selected.size) else "",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    if (state.selected.isNotEmpty()) str("Export saves selected pages · other actions apply to selection") else str("Tap pages to select · changes are saved to a new copy on export"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                            }
                            TextButton(onClick = { vm.selectAll() }) { Text(if (state.selected.size == plan.pageCount) str("Clear") else str("Select all")) }
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(124.dp),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(plan.pages) { index, page ->
                            val selected = index in state.selected
                            val rotation = page.rotationDelta % 4
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                                    .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                    .clickable { vm.toggleSelection(index) }
                                    .padding(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(0.74f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    Text(
                                        (index + 1).toString(),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.align(Alignment.Center),
                                    )
                                    if (rotation != 0) {
                                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)) {
                                            Text("↻ ${(rotation * 90)}°", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                    }
                                    if (page.crop != null) {
                                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.align(Alignment.BottomStart).padding(5.dp)) {
                                            Text(str("Crop"), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                    }
                                    if (selected) {
                                        Box(modifier = Modifier.align(Alignment.TopStart).padding(5.dp).size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(PagePlanEditor.describe(page), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Surface(shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp), tonalElevation = 4.dp, shadowElevation = 8.dp) {
                        Column(modifier = Modifier.navigationBarsPadding().padding(vertical = 8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                StudioAction(Icons.Outlined.Undo, str("Move left"), enabled = state.selected.isNotEmpty()) { vm.moveSelected(false) }
                                StudioAction(Icons.Outlined.Redo, str("Move right"), enabled = state.selected.isNotEmpty()) { vm.moveSelected(true) }
                                StudioAction(Icons.Outlined.RotateRight, str("Rotate 90°"), enabled = state.selected.isNotEmpty()) { vm.rotateSelected(true) }
                                StudioAction(Icons.Outlined.ContentCopy, str("Duplicate"), enabled = state.selected.isNotEmpty()) { vm.duplicateSelected() }
                                StudioAction(Icons.Outlined.DeleteOutline, str("Delete"), enabled = state.selected.isNotEmpty()) { deletePending = true }
                                StudioAction(Icons.Outlined.Crop, str("Crop"), enabled = state.selected.isNotEmpty()) { showCropDialog = true }
                                StudioAction(Icons.Outlined.PostAdd, str("Blank page"), enabled = true) { showBlankDialog = true }
                                StudioAction(Icons.Outlined.InsertDriveFile, str("Insert PDF"), enabled = true) { pdfPicker.launch(arrayOf("application/pdf")) }
                                StudioAction(Icons.Outlined.Image, str("Images"), enabled = true) { imagePicker.launch(arrayOf("image/*")) }
                                StudioAction(Icons.Outlined.WaterDrop, str("Page numbers")) {
                                    vm.addDecoration(TextOverlaySpec(OverlayAnchor.FOOTER_CENTER, "Page {page} of {pages}", fontSizePt = 10f, colorArgb = 0xFF50463C, opacity = 0.85f))
                                }
                                StudioAction(Icons.Outlined.Edit, str("Header")) { decorationDraft = OverlayAnchor.HEADER_LEFT to "{title}" }
                                StudioAction(Icons.Outlined.Edit, str("Footer")) { decorationDraft = OverlayAnchor.FOOTER_CENTER to "{title} · {date}" }
                                StudioAction(Icons.Outlined.WaterDrop, str("Watermark")) { decorationDraft = OverlayAnchor.WATERMARK_CENTER to "DRAFT" }
                            }
                            if (state.decorations.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    state.decorations.forEachIndexed { index, spec ->
                                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                                            Row(modifier = Modifier.padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(spec.text.take(18), style = MaterialTheme.typography.labelSmall)
                                                IconButton(onClick = { vm.removeDecoration(index) }, modifier = Modifier.size(28.dp)) {
                                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Remove"), modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)) {
                                Button(
                                    onClick = {
                                        exportSelectedOnly = state.selected.isNotEmpty()
                                        val suffix = if (exportSelectedOnly) "selected-pages" else "edited"
                                        exportLauncher.launch("${safeName(state.document?.title)}-$suffix.pdf")
                                    },
                                    enabled = !state.exporting,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    if (state.exporting) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                        Spacer(Modifier.width(8.dp))
                                        Text(str("Exporting…"))
                                    } else {
                                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (state.selected.isNotEmpty()) str("Export selected pages") else str("Export PDF"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 150.dp))
    }

    if (showBlankDialog) {
        BlankPageDialog(
            onDismiss = { showBlankDialog = false },
            onAdd = { w, h -> showBlankDialog = false; vm.addBlankPage(w, h) },
        )
    }
    if (showCropDialog) {
        CropDialog(
            onDismiss = { showCropDialog = false },
            onApply = { rect -> showCropDialog = false; vm.cropSelected(rect) },
        )
    }
    state.pendingExternal?.let { pending ->
        ExternalPdfDialog(
            pending = pending,
            onDismiss = { vm.dismissExternal() },
            onInsert = { start, end -> vm.confirmExternalPdf(start, end) },
        )
    }
    decorationDraft?.let { (anchor, initial) ->
        TextInputDialog(
            title = when (anchor) {
                OverlayAnchor.HEADER_LEFT -> str("Header")
                OverlayAnchor.FOOTER_CENTER -> str("Footer")
                else -> str("Watermark")
            },
            label = str("Type text…"),
            initial = initial,
            confirmLabel = str("Apply"),
            supportingText = str("Tokens: {page} {pages} {title} {date}"),
            onConfirm = { text ->
                decorationDraft = null
                when (anchor) {
                    OverlayAnchor.HEADER_LEFT -> vm.addDecoration(TextOverlaySpec(anchor, text, fontSizePt = 9f, colorArgb = 0xFF50463C, opacity = 0.8f))
                    OverlayAnchor.FOOTER_CENTER -> vm.addDecoration(TextOverlaySpec(anchor, text, fontSizePt = 9f, colorArgb = 0xFF50463C, opacity = 0.8f))
                    else -> vm.addDecoration(TextOverlaySpec(OverlayAnchor.WATERMARK_CENTER, text, fontSizePt = 52f, colorArgb = 0xFFC25A12, opacity = 0.18f, rotationDeg = -32f, bold = true))
                }
            },
            onDismiss = { decorationDraft = null },
        )
    }
    if (deletePending) {
        ConfirmDialog(
            title = str("Delete selected pages?"),
            text = str("The pages are removed from the edited copy only. The original PDF is never modified."),
            confirmLabel = str("Delete"),
            destructive = true,
            onConfirm = { deletePending = false; vm.deleteSelectedAndClear() },
            onDismiss = { deletePending = false },
        )
    }
    state.lastOutcome?.let { outcome ->
        AlertDialog(
            onDismissRequest = { vm.clearOutcome() },
            title = { Text(str("Export complete")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(str("Pages") + ": ${outcome.pageCount}")
                    outcome.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { vm.clearOutcome() }) { Text(str("OK")) } },
        )
    }
    state.exportError?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.clearExportError() },
            title = { Text(str("Export failed")) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { vm.clearExportError() }) { Text(str("OK")) } },
        )
    }
}

private fun safeName(title: String?): String = (title ?: "document").replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60).ifBlank { "document" }

@Composable
private fun StudioAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val fg = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)
    Column(
        modifier = Modifier.width(68.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(21.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PasswordUnlockForm(onSubmit: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    OutlinedTextField(
        value = password, onValueChange = { password = it }, label = { Text(str("Password")) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
    )
    Button(onClick = { onSubmit(password) }, enabled = password.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text(str("Unlock")) }
}

@Composable
private fun BlankPageDialog(onDismiss: () -> Unit, onAdd: (Float, Float) -> Unit) {
    var width by remember { mutableStateOf("595") }
    var height by remember { mutableStateOf("842") }
    var preset by remember { mutableStateOf("A4") }
    val presets = listOf("A4" to (595f to 842f), "Letter" to (612f to 792f), "A5" to (420f to 595f), "Square" to (600f to 600f))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("Blank page")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { (label, dims) ->
                        OutlinedButton(onClick = {
                            preset = label; width = dims.first.toInt().toString(); height = dims.second.toInt().toString()
                        }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { Text(label, fontWeight = if (preset == label) FontWeight.Bold else FontWeight.Normal) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = width, onValueChange = { width = it.filter { c -> c.isDigit() }.take(5) }, label = { Text(str("Width") + " (pt)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = height, onValueChange = { height = it.filter { c -> c.isDigit() }.take(5) }, label = { Text(str("Height") + " (pt)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                Text(str("Inserted after the selected page, or at the end."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            val w = width.toFloatOrNull(); val h = height.toFloatOrNull()
            TextButton(onClick = { if (w != null && h != null) onAdd(w, h) }, enabled = (w ?: 0f) in 36f..20000f && (h ?: 0f) in 36f..20000f) { Text(str("Add")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}

@Composable
private fun CropDialog(onDismiss: () -> Unit, onApply: (NormalizedRect?) -> Unit) {
    var left by remember { mutableStateOf(0f) }
    var top by remember { mutableStateOf(0f) }
    var right by remember { mutableStateOf(0f) }
    var bottom by remember { mutableStateOf(0f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("Crop")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(str("Trim margins on selected pages (percent)"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                MarginSlider(str("Left"), left) { left = it }
                MarginSlider(str("Top"), top) { top = it }
                MarginSlider(str("Right"), right) { right = it }
                MarginSlider(str("Bottom"), bottom) { bottom = it }
                TextButton(onClick = { onApply(null) }) { Text(str("Clear crop")) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val rect = NormalizedRect(left / 100f, top / 100f, 1f - right / 100f, 1f - bottom / 100f).normalized()
                onApply(rect)
            }, enabled = left + right < 85f && top + bottom < 85f) { Text(str("Apply")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}

@Composable
private fun MarginSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(54.dp))
        Slider(value = value, onValueChange = { onChange(it.coerceIn(0f, 40f)) }, valueRange = 0f..40f, modifier = Modifier.weight(1f))
        Text("${value.toInt()}%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(38.dp))
    }
}

@Composable
private fun ExternalPdfDialog(pending: PendingExternalPdf, onDismiss: () -> Unit, onInsert: (Int, Int) -> Unit) {
    var start by remember { mutableStateOf("1") }
    var end by remember { mutableStateOf(pending.pageCount.toString()) }
    val s = start.toIntOrNull(); val e = end.toIntOrNull()
    val valid = s != null && e != null && s in 1..pending.pageCount && e in s..pending.pageCount
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("Insert PDF")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(str("Pages") + " (1–${pending.pageCount})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = start, onValueChange = { start = it.filter { c -> c.isDigit() }.take(6) }, label = { Text(str("Page %1\$d", 1).take(4)) }, singleLine = true, isError = !valid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = end, onValueChange = { end = it.filter { c -> c.isDigit() }.take(6) }, label = { Text(str("Page %1\$d", 2).take(4)) }, singleLine = true, isError = !valid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                Text(str("Inserted after the selected page, or at the end."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { if (valid) onInsert(s!!, e!!) }, enabled = valid) { Text(str("Insert")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}
