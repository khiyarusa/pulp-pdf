package dev.pumpkinlabs.pulp.feature.reader.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.asImageBitmap
import dev.pumpkinlabs.pulp.core.common.annotation.ColorPalette
import dev.pumpkinlabs.pulp.core.common.annotation.NamedColor
import dev.pumpkinlabs.pulp.core.common.annotation.SizeControl
import dev.pumpkinlabs.pulp.core.common.reader.PageColorFilters
import dev.pumpkinlabs.pulp.core.common.annotation.ToolStylePolicy
import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationMode
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary
import dev.pumpkinlabs.pulp.core.common.model.Bookmark
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.OutlineNode
import dev.pumpkinlabs.pulp.core.common.model.PageTransition
import dev.pumpkinlabs.pulp.core.common.model.PdfSearchHit
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import dev.pumpkinlabs.pulp.core.common.model.ReaderPreferences
import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.ReadingTheme
import dev.pumpkinlabs.pulp.core.common.model.SearchSource
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.Tool
import dev.pumpkinlabs.pulp.core.ui.components.ColorDot
import dev.pumpkinlabs.pulp.core.ui.components.PulpBottomSheet
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.components.TextInputDialog
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.i18n.toolName
import dev.pumpkinlabs.pulp.core.ui.theme.PulpTokens
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingBackdropPresets
import kotlin.math.roundToInt
import dev.pumpkinlabs.pulp.core.ui.util.Formats
import dev.pumpkinlabs.pulp.feature.reader.AnnotationDialogRequest
import dev.pumpkinlabs.pulp.feature.reader.ReaderUiState
import dev.pumpkinlabs.pulp.feature.reader.SearchUiState
import dev.pumpkinlabs.pulp.feature.reader.view.ReaderPageView
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

enum class ReaderSheet { SEARCH, OUTLINE, STUDY, DISPLAY, GOTO, EXPORT, STYLE }


// -------------------------------------------------------------------------------------------
// Search
// -------------------------------------------------------------------------------------------

@Composable
fun SearchSheet(
    search: SearchUiState,
    hasOcrPages: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onSelectResult: (PdfSearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    // Keep keystrokes local so the search field never waits on ReaderScreen recomposition or a
    // document scan; the ViewModel receives text immediately and debounces page scanning itself.
    var query by remember { mutableStateOf(search.query) }
    val normalized = query.trim()
    val isCurrentQuery = normalized == search.query.trim()
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    PulpBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Text(str("Search in document"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { value ->
                    query = value.take(120)
                    onQueryChange(query)
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                placeholder = { Text(str("Search text")) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) ({
                    IconButton(onClick = {
                        query = ""
                        onQueryChange("")
                    }) { Icon(Icons.Outlined.Close, contentDescription = str("Clear")) }
                }) else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit(query) }),
                shape = RoundedCornerShape(16.dp),
            )
            if (search.searching && isCurrentQuery) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        if (search.totalPages > 0) "${str("Searching…")} ${search.progressPages} / ${search.totalPages}" else str("Searching…"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (search.totalPages > 0) search.progressPages.toFloat() / search.totalPages else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (search.searched && isCurrentQuery) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (search.results.isEmpty()) str("No matches found") else str("%1\$d results", search.results.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (hasOcrPages && !search.searching) {
                Text(
                    str("OCR") + " · " + str("OCR text is included in search results"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            if (search.results.isNotEmpty() && isCurrentQuery && !search.searching) {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                    itemsIndexed(
                        search.results,
                        key = { index, hit -> "$index:${hit.pageIndex}:${hit.startChar}:${hit.source}" },
                    ) { _, hit ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectResult(hit) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    str("Page %1\$d", hit.pageIndex + 1),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (hit.source == SearchSource.OCR) {
                                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                                        Text("OCR", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(hit.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            } else {
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

// -------------------------------------------------------------------------------------------
// Outline
// -------------------------------------------------------------------------------------------

private data class OutlineRow(val node: OutlineNode, val depth: Int)

private fun flattenOutline(nodes: List<OutlineNode>, depth: Int = 0, out: MutableList<OutlineRow> = ArrayList()): List<OutlineRow> {
    for (n in nodes) {
        if (out.size >= 1500) break
        out.add(OutlineRow(n, depth.coerceAtMost(8)))
        flattenOutline(n.children, depth + 1, out)
    }
    return out
}

@Composable
fun OutlineSheet(outline: List<OutlineNode>, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    val rows = remember(outline) { flattenOutline(outline) }
    PulpBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Text(str("Outline"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            if (rows.isEmpty()) {
                Text(str("No outline in this document"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
                    items(rows.size) { index ->
                        val row = rows[index]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(row.node.pageIndex) }
                                .padding(start = (8 + row.depth * 16).dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                row.node.title,
                                style = if (row.depth == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(str("Page %1\$d", row.node.pageIndex + 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------
// Go to page
// -------------------------------------------------------------------------------------------

@Composable
fun GoToPageSheet(pageCount: Int, currentPage: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    if (pageCount <= 0) return
    var text by remember { mutableStateOf((currentPage + 1).toString()) }
    var slider by remember { mutableStateOf((currentPage + 1).toFloat()) }
    val parsed = text.trim().toIntOrNull()
    val valid = parsed != null && parsed in 1..pageCount
    PulpBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Text(str("Go to page"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            Text(str("Page %1\$d of %2\$d", slider.toInt().coerceIn(1, pageCount), pageCount), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (pageCount > 1) {
                Slider(
                    value = slider.coerceIn(1f, pageCount.toFloat()),
                    onValueChange = {
                        slider = it
                        text = it.toInt().coerceIn(1, pageCount).toString()
                    },
                    valueRange = 1f..pageCount.toFloat(),
                    steps = if (pageCount in 3..120) pageCount - 2 else 0,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = { value ->
                    text = value.filter { it.isDigit() }.take(7)
                    text.toIntOrNull()?.takeIf { it in 1..pageCount }?.let { slider = it.toFloat() }
                },
                label = { Text(str("Page number")) },
                isError = text.isNotEmpty() && !valid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (valid) onGo((parsed ?: 1) - 1) }),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onGo(0) }, modifier = Modifier.weight(1f)) { Text(str("Page %1\$d", 1)) }
                OutlinedButton(onClick = { onGo(pageCount - 1) }, modifier = Modifier.weight(1f)) { Text(str("Page %1\$d", pageCount)) }
                Button(onClick = { onGo((parsed ?: 1) - 1) }, enabled = valid, modifier = Modifier.weight(1f)) { Text(str("OK")) }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------
// Display & reader settings
// -------------------------------------------------------------------------------------------

@Composable
fun DisplaySheet(
    prefs: ReaderPreferences,
    onUpdate: ((ReaderPreferences) -> ReaderPreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    PulpBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text(str("Display options"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            SettingLabel(str("Layout"))
            ChipRow {
                PulpChip(str("Continuous"), prefs.layoutMode == ReaderLayoutMode.CONTINUOUS, { onUpdate { it.copy(layoutMode = ReaderLayoutMode.CONTINUOUS) } })
                PulpChip(str("Single page"), prefs.layoutMode == ReaderLayoutMode.SINGLE_PAGE, { onUpdate { it.copy(layoutMode = ReaderLayoutMode.SINGLE_PAGE) } })
                PulpChip(str("Two-page spread"), prefs.layoutMode == ReaderLayoutMode.TWO_PAGE, { onUpdate { it.copy(layoutMode = ReaderLayoutMode.TWO_PAGE) } })
            }
            SettingLabel(str("Fit"))
            ChipRow {
                PulpChip(str("Width"), prefs.fitMode == FitMode.WIDTH, { onUpdate { it.copy(fitMode = FitMode.WIDTH) } })
                PulpChip(str("Whole page"), prefs.fitMode == FitMode.PAGE, { onUpdate { it.copy(fitMode = FitMode.PAGE) } })
            }
            SettingLabel(str("Theme"))
            ChipRow {
                ReadingTheme.values().forEach { theme ->
                    val label = when (theme) {
                        ReadingTheme.PAPER -> str("Paper")
                        ReadingTheme.SEPIA -> str("Sepia")
                        ReadingTheme.NIGHT -> str("Night")
                        ReadingTheme.BLACK -> str("Black")
                        ReadingTheme.CUSTOM -> str("Custom color")
                    }
                    PulpChip(label, prefs.readingTheme == theme, { onUpdate { it.copy(readingTheme = theme) } })
                }
            }
            if (prefs.readingTheme == ReadingTheme.CUSTOM) {
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    ReadingBackdropPresets.forEach { argb ->
                        ColorDot(
                            color = Color(argb.toInt()),
                            selected = prefs.customBackgroundArgb == argb,
                            onClick = { onUpdate { it.copy(customBackgroundArgb = argb) } },
                            size = 32.dp,
                            label = Formats.hex(argb),
                        )
                    }
                }
            }
            SettingLabel(str("Page filter"))
            ChipRow {
                listOf(
                    PageColorFilters.NONE to str("Normal"),
                    PageColorFilters.NIGHT to str("Night soft"),
                    PageColorFilters.INVERT to str("Invert"),
                    PageColorFilters.GRAYSCALE to str("Grayscale"),
                    PageColorFilters.SEPIA to str("Sepia pages"),
                ).forEach { (value, label) ->
                    PulpChip(
                        label,
                        PageColorFilters.normalize(prefs.pageFilter) == value,
                        { onUpdate { it.copy(pageFilter = value) } },
                    )
                }
            }
            SettingLabel(str("Brightness"))
            var brightnessDraft by remember(prefs.brightness) {
                mutableFloatStateOf(if (prefs.brightness < 0f) 0.5f else prefs.brightness.coerceIn(0.05f, 1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Slider(
                    value = brightnessDraft,
                    onValueChange = { v -> brightnessDraft = v.coerceIn(0.05f, 1f) },
                    onValueChangeFinished = { onUpdate { it.copy(brightness = brightnessDraft) } },
                    valueRange = 0.05f..1f,
                    modifier = Modifier.weight(1f),
                )
                PulpChip(str("Auto"), prefs.brightness < 0f, { onUpdate { it.copy(brightness = -1f) } })
            }
            SettingRow(str("Keep screen on"), prefs.keepScreenOn) { on -> onUpdate { it.copy(keepScreenOn = on) } }
            SettingRow(str("Lock orientation"), prefs.lockOrientation) { on -> onUpdate { it.copy(lockOrientation = on) } }
            SettingRow(str("Tap margins to turn pages"), prefs.tapTurnsPage) { on -> onUpdate { it.copy(tapTurnsPage = on) } }
            SettingLabel(str("Page transitions"))
            ChipRow {
                PulpChip(str("Instant"), prefs.pageTransition == PageTransition.NONE, { onUpdate { it.copy(pageTransition = PageTransition.NONE) } })
                // Older builds default to FADE; present it as the animated "Smooth" option so a
                // default preference never leaves both chips visually unselected.
                PulpChip(
                    str("Smooth"),
                    prefs.pageTransition != PageTransition.NONE,
                    { onUpdate { it.copy(pageTransition = PageTransition.SLIDE) } },
                )
            }
            SettingLabel(str("Stylus & drawing"))
            SettingRow(str("Draw with stylus only"), prefs.stylusOnlyDrawing) { on -> onUpdate { it.copy(stylusOnlyDrawing = on) } }
            SettingRow(str("Palm rejection"), prefs.palmRejection) { on -> onUpdate { it.copy(palmRejection = on) } }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun SettingRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

// -------------------------------------------------------------------------------------------
// Export
// -------------------------------------------------------------------------------------------

@Composable
fun ExportSheet(
    exporting: Boolean,
    hasOcrPages: Boolean,
    onFlattened: () -> Unit,
    onSearchable: () -> Unit,
    onText: () -> Unit,
    onImages: () -> Unit,
    onProject: (includeDocuments: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var includeProjectDocuments by remember { mutableStateOf(false) }
    PulpBottomSheet(onDismiss = { if (!exporting) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text(str("Export document"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                str("The source file is never modified. Pulp writes a new copy to the location you choose."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (exporting) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(str("Exporting…"), style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(12.dp))
            ExportOption(Icons.Outlined.PictureAsPdf, str("Flattened PDF"), str("Original pages with annotations visibly merged into the page content. Text remains selectable."), enabled = !exporting, onClick = onFlattened)
            ExportOption(
                Icons.Outlined.Search, str("Searchable OCR PDF"),
                if (hasOcrPages) str("Rasterized copy with an invisible OCR text layer.") else str("OCR has not been run on this document yet"),
                enabled = hasOcrPages && !exporting, onClick = onSearchable,
            )
            ExportOption(Icons.Outlined.TextSnippet, str("Plain text (.txt)"), str("All embedded text plus OCR text for scanned pages."), enabled = !exporting, onClick = onText)
            ExportOption(Icons.Outlined.FolderZip, str("Images (.zip)"), str("Images embedded in the PDF, extracted as JPEG/PNG files."), enabled = !exporting, onClick = onImages)
            ExportOption(Icons.Outlined.Description, str("Pulp project package"), str("Editable annotations, study data and settings, with optional source PDFs. Restore from Backup & Restore."), enabled = !exporting, onClick = { onProject(includeProjectDocuments) })
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(str("Include managed PDF copies"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Switch(
                    checked = includeProjectDocuments,
                    onCheckedChange = { includeProjectDocuments = it },
                    enabled = !exporting,
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ExportOption(icon: ImageVector, title: String, body: String, enabled: Boolean, onClick: () -> Unit) {
    val alpha = if (enabled) 1f else 0.4f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = alpha)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha), modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        }
    }
}

// -------------------------------------------------------------------------------------------
// Style / color sheet
// -------------------------------------------------------------------------------------------

private val SMOOTHING_BRUSHES = setOf(
    BrushKind.BALLPOINT, BrushKind.FINE_PEN, BrushKind.PENCIL, BrushKind.INK_PEN,
    BrushKind.BRUSH, BrushKind.MARKER, BrushKind.HIGHLIGHTER,
)
private val PRESSURE_BRUSHES = setOf(BrushKind.BALLPOINT, BrushKind.PENCIL, BrushKind.INK_PEN, BrushKind.BRUSH, BrushKind.MARKER)

@Composable
private fun styleToolName(tool: Tool?): String = toolName(tool)

/**
 * Unified tool settings sheet. All changes are previewed live locally and committed as one
 * update (on slider release / preset tap / color tap), preventing per-frame undo entries or
 * persistence storms. It can always be closed with Done, back, scrim tap or swipe-down; the
 * reader returns immediately to the previous drawing tool and style.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleSheet(
    state: ReaderUiState,
    selectedAnnotations: List<Annotation>,
    onColor: (Long) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onAutoColor: () -> Unit,
    onApply: ((AnnotationStyle) -> AnnotationStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val forSelection = state.mode != AnnotationMode.DRAWING && selectedAnnotations.isNotEmpty()
    val unlocked = selectedAnnotations.filter { !it.locked }
    val allLocked = forSelection && unlocked.isEmpty()
    val targetAnnotation = if (forSelection) unlocked.firstOrNull() else null
    val targetStyle = targetAnnotation?.style
        ?: if (forSelection) selectedAnnotations.firstOrNull()?.style ?: state.activeStyle else state.activeStyle
    val control = if (forSelection) ToolStylePolicy.sizeControl(unlocked) else ToolStylePolicy.sizeControl(state.activeTool)
    val activeTool = if (forSelection) null else state.activeTool
    val valueKey = buildString {
        append(if (forSelection) "selection:" + selectedAnnotations.joinToString(",") { it.id } else "tool:${activeTool?.name}")
        append(":${targetStyle.widthPt}:${targetStyle.fontSizePt}:${targetStyle.colorArgb}")
    }
    var draftWidth by remember(valueKey) { mutableFloatStateOf(targetStyle.widthPt) }
    var draftFont by remember(valueKey) { mutableFloatStateOf(targetStyle.fontSizePt) }
    var draftAlpha by remember(valueKey) { mutableFloatStateOf(targetStyle.alpha) }
    var draftSmoothing by remember(valueKey) { mutableFloatStateOf(targetStyle.smoothing) }
    var hex by remember(valueKey) { mutableStateOf(Formats.hex(targetStyle.colorArgb)) }
    var hexError by remember(valueKey) { mutableStateOf(false) }
    var showRgb by remember(valueKey) { mutableStateOf(false) }
    var draftR by remember(valueKey) { mutableFloatStateOf(ColorPalette.red(targetStyle.colorArgb).toFloat()) }
    var draftG by remember(valueKey) { mutableFloatStateOf(ColorPalette.green(targetStyle.colorArgb).toFloat()) }
    var draftB by remember(valueKey) { mutableFloatStateOf(ColorPalette.blue(targetStyle.colorArgb).toFloat()) }
    val currentOpaque = ColorPalette.opaque(targetStyle.colorArgb)
    val palette = remember(activeTool, forSelection, targetStyle.brush) {
        if (forSelection) {
            if (targetStyle.brush == BrushKind.HIGHLIGHTER) ColorPalette.highlighterColors else ColorPalette.penColors
        } else {
            ColorPalette.paletteFor(activeTool)
        }
    }

    val mixedColor = ColorPalette.composeRgb(draftR.roundToInt(), draftG.roundToInt(), draftB.roundToInt())
    val previewStyle = targetStyle.copy(
        widthPt = draftWidth,
        fontSizePt = draftFont,
        alpha = draftAlpha,
        smoothing = draftSmoothing,
        colorArgb = if (showRgb) mixedColor else targetStyle.colorArgb,
    )
    val widthRange = if (forSelection) 0.25f..144f else ToolStylePolicy.widthRange(activeTool ?: Tool.BALLPOINT)
    val fontRange = if (forSelection) 6f..72f else ToolStylePolicy.fontRange(activeTool ?: Tool.TEXT_BOX)
    val sliderValue = when (control) {
        SizeControl.STROKE_WIDTH -> draftWidth.coerceIn(widthRange.start, widthRange.endInclusive)
        SizeControl.FONT_SIZE -> draftFont.coerceIn(fontRange.start, fontRange.endInclusive)
        SizeControl.NONE -> 0f
    }
    val sliderRange = if (control == SizeControl.FONT_SIZE) fontRange else widthRange
    val sliderLabel = if (control == SizeControl.FONT_SIZE) str("Font size") else str("Thickness")
    val presets = ToolStylePolicy.sizePresets(if (forSelection) null else activeTool, control, targetAnnotation)
    val textOnly = control == SizeControl.FONT_SIZE
    val canEdit = !allLocked

    fun commitSize(value: Float) {
        if (!canEdit) return
        when (control) {
            SizeControl.STROKE_WIDTH -> {
                draftWidth = value
                onApply { it.copy(widthPt = value) }
            }
            SizeControl.FONT_SIZE -> {
                draftFont = value
                onApply { it.copy(fontSizePt = value) }
            }
            SizeControl.NONE -> Unit
        }
    }

    PulpBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (forSelection) str("Edit selection") else str("Color & size"),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        if (forSelection) {
                            if (allLocked) str("Selected objects are locked") else str("Changes apply to the selected objects")
                        } else {
                            styleToolName(activeTool)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onDismiss) { Text(str("Done"), fontWeight = FontWeight.SemiBold) }
            }
            Spacer(Modifier.height(10.dp))
            ToolSettingsPreview(style = previewStyle, tool = activeTool, control = control)
            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str(if (ColorPalette.isHighlighterTool(if (forSelection) null else activeTool) || palette == ColorPalette.highlighterColors) "Highlighter palette" else "Pen palette"),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { if (canEdit) { hexError = false; onAutoColor() } },
                    enabled = canEdit,
                ) {
                    Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str("Auto color"))
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                palette.forEach { swatch ->
                    ColorDot(
                        color = Color(swatch.argb.toInt()),
                        selected = currentOpaque == swatch.argb,
                        onClick = {
                            if (canEdit) { hexError = false; onColor(ColorPalette.opaque(swatch.argb)) }
                        },
                        size = 26.dp,
                        label = str(swatch.name),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(str("Favorites"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                state.favoriteColors.forEach { argb ->
                    val safe = ColorPalette.opaque(argb)
                    ColorDot(
                        color = Color(safe.toInt()),
                        selected = currentOpaque == safe,
                        onClick = { if (canEdit) { hexError = false; onColor(safe) } },
                        size = 30.dp,
                        label = Formats.hex(safe),
                    )
                }
                IconButton(onClick = { if (canEdit) onToggleFavorite(currentOpaque) }, enabled = canEdit) {
                    Icon(
                        Icons.Outlined.Star,
                        contentDescription = if (currentOpaque in state.favoriteColors) str("Remove from favorites") else str("Add to favorites"),
                        tint = if (currentOpaque in state.favoriteColors) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.recentColors.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(str("Recent colors"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    state.recentColors.forEach { argb ->
                        val safe = ColorPalette.opaque(argb)
                        ColorDot(
                            color = Color(safe.toInt()),
                            selected = currentOpaque == safe,
                            onClick = { if (canEdit) { hexError = false; onColor(safe) } },
                            size = 30.dp,
                            label = Formats.hex(safe),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(str("Custom color"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = hex,
                    onValueChange = { value -> hex = value.take(9); hexError = false },
                    label = { Text(str("Hex color")) },
                    singleLine = true,
                    enabled = canEdit,
                    isError = hexError,
                    textStyle = TextStyle(textDirection = TextDirection.Ltr),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                )
                OutlinedButton(onClick = {
                    if (!canEdit) return@OutlinedButton
                    val parsed = Formats.parseHex(hex)?.let { ColorPalette.opaque(it) }
                    if (parsed == null) hexError = true else { hexError = false; onColor(parsed) }
                }, enabled = canEdit) { Text(str("Apply")) }
            }
            if (hexError) {
                Text(str("Enter a color as #RRGGBB"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { if (canEdit) showRgb = !showRgb },
                    enabled = canEdit,
                ) {
                    Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(Color(currentOpaque.toInt())))
                    Spacer(Modifier.width(6.dp))
                    Text(if (showRgb) str("Hide RGB mixer") else str("RGB mixer"))
                }
                Text(
                    Formats.hex(currentOpaque) + " · " + str("Opacity") + " ${(previewStyle.alpha * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (showRgb) {
                RgbChannelSlider(str("Red"), draftR, { draftR = it }, enabled = canEdit)
                RgbChannelSlider(str("Green"), draftG, { draftG = it }, enabled = canEdit)
                RgbChannelSlider(str("Blue"), draftB, { draftB = it }, enabled = canEdit)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(mixedColor.toInt()))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                    )
                    Text(
                        String.format(Locale.US, "#%06X", mixedColor and 0xFFFFFFL) + " · RGB(${draftR.roundToInt()}, ${draftG.roundToInt()}, ${draftB.roundToInt()})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            if (canEdit) {
                                hexError = false
                                onColor(mixedColor)
                                showRgb = false
                            }
                        },
                        enabled = canEdit,
                    ) { Text(str("Apply")) }
                }
            }

            if (control != SizeControl.NONE) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$sliderLabel: ${"%.1f".format(Locale.US, sliderValue)} pt",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (!allLocked) {
                        Text(str("Size presets"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Slider(
                    value = sliderValue,
                    onValueChange = { v ->
                        if (!canEdit) return@Slider
                        if (control == SizeControl.FONT_SIZE) draftFont = v else draftWidth = v
                    },
                    onValueChangeFinished = {
                        if (canEdit) {
                            val value = if (control == SizeControl.FONT_SIZE) draftFont else draftWidth
                            onApply {
                                if (control == SizeControl.FONT_SIZE) it.copy(fontSizePt = value) else it.copy(widthPt = value)
                            }
                        }
                    },
                    valueRange = sliderRange,
                    enabled = canEdit,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (presets.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        presets.forEach { preset ->
                            val selected = kotlin.math.abs(preset - sliderValue) < 0.05f
                            PulpChip(
                                text = "%.1f".format(Locale.US, preset) + " pt",
                                selected = selected,
                                onClick = { commitSize(preset) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "${str("Opacity")}: ${(draftAlpha * 100).toInt()}%",
                style = MaterialTheme.typography.titleSmall,
            )
            Slider(
                value = draftAlpha.coerceIn(0.05f, 1f),
                onValueChange = { v -> if (canEdit) draftAlpha = v.coerceIn(0.05f, 1f) },
                onValueChangeFinished = {
                    if (canEdit) onApply { it.copy(alpha = draftAlpha.coerceIn(0.05f, 1f)) }
                },
                valueRange = 0.05f..1f,
                enabled = canEdit,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!textOnly && control != SizeControl.NONE && previewStyle.brush in SMOOTHING_BRUSHES) {
                Text(
                    "${str("Smoothing")}: ${(draftSmoothing * 100).toInt()}%",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = draftSmoothing.coerceIn(0f, 0.9f),
                    onValueChange = { v -> if (canEdit) draftSmoothing = v.coerceIn(0f, 0.9f) },
                    onValueChangeFinished = {
                        if (canEdit) onApply { it.copy(smoothing = draftSmoothing.coerceIn(0f, 0.9f)) }
                    },
                    valueRange = 0f..0.9f,
                    enabled = canEdit,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!textOnly && control != SizeControl.NONE && previewStyle.brush in PRESSURE_BRUSHES) {
                SettingRow(str("Pressure sensitivity"), targetStyle.pressureEnabled) { on ->
                    if (canEdit) onApply { it.copy(pressureEnabled = on) }
                }
            }
            if (forSelection && !allLocked && selectedAnnotations.any { it.locked }) {
                Text(
                    str("Locked objects will not be changed"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(str("Done"))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun RgbChannelSlider(label: String, value: Float, onValueChange: (Float) -> Unit, enabled: Boolean) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(42.dp))
        Slider(
            value = value.coerceIn(0f, 255f),
            onValueChange = onValueChange,
            valueRange = 0f..255f,
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        Text(
            value.roundToInt().toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(32.dp),
        )
    }
}

@Composable
private fun ToolSettingsPreview(style: AnnotationStyle, tool: Tool?, control: SizeControl) {
    val color = Color(style.colorArgb.toInt()).copy(alpha = style.alpha.coerceIn(0.05f, 1f))
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().height(96.dp),
    ) {
        if (control == SizeControl.FONT_SIZE) {
            Box(modifier = Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = if (tool == Tool.STICKY_NOTE) str("Note preview") else "Aa",
                    color = color,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = style.fontSizePt.coerceIn(8f, 30f).sp,
                    ),
                )
            }
        } else {
            Canvas(modifier = Modifier.fillMaxWidth().height(96.dp)) {
                val stroke = (style.widthPt.coerceIn(0.5f, 40f) * 0.8f).coerceAtLeast(1.2f)
                val path = Path().apply {
                    moveTo(size.width * 0.08f, size.height * 0.62f)
                    cubicTo(
                        size.width * 0.28f, size.height * 0.18f,
                        size.width * 0.48f, size.height * 0.86f,
                        size.width * 0.66f, size.height * 0.42f,
                    )
                    cubicTo(
                        size.width * 0.78f, size.height * 0.18f,
                        size.width * 0.86f, size.height * 0.62f,
                        size.width * 0.93f, size.height * 0.50f,
                    )
                }
                val isEraser = tool?.isEraser == true
                if (isEraser) {
                    val radius = (style.widthPt.coerceIn(2f, 48f) * 0.5f).coerceIn(4f, 34f)
                    drawCircle(color = color.copy(alpha = 0.16f), radius = radius, center = Offset(size.width * 0.45f, size.height * 0.5f))
                    drawCircle(color = color, radius = radius, center = Offset(size.width * 0.45f, size.height * 0.5f), style = Stroke(width = 1.6f))
                    drawCircle(color = color.copy(alpha = 0.65f), radius = 2.4f, center = Offset(size.width * 0.72f, size.height * 0.5f))
                } else {
                    val isHighlighter = style.brush == BrushKind.HIGHLIGHTER || style.brush == BrushKind.MARKER
                    val displayColor = if (isHighlighter) color.copy(alpha = (style.alpha * 0.7f).coerceIn(0.15f, 1f)) else color
                    drawPath(
                        path = path,
                        color = displayColor,
                        style = Stroke(
                            width = stroke,
                            cap = if (isHighlighter) StrokeCap.Butt else StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                    if (isHighlighter) {
                        drawPath(
                            path = path,
                            color = displayColor.copy(alpha = (displayColor.alpha * 0.65f).coerceIn(0.05f, 1f)),
                            style = Stroke(width = stroke * 0.82f, cap = StrokeCap.Butt, join = StrokeJoin.Round),
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------
// Study sheet
// -------------------------------------------------------------------------------------------

@Composable
fun StudySheet(
    state: ReaderUiState,
    onDismiss: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onAddNote: () -> Unit,
    onDeleteNote: (String) -> Unit,
    onAddFlashcard: () -> Unit,
    onDeleteFlashcard: (String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleImportant: () -> Unit,
    onDeleteHighlight: (String) -> Unit,
    onStopSpeech: () -> Unit,
    onRateChange: (Float) -> Unit,
) {
    var tab by remember { mutableStateOf(0) }
    val tabs = listOf(str("Bookmarks"), str("Notes"), str("Highlights"), str("Flashcards"), str("Read aloud"))
    PulpBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Text(str("Study"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tabs.forEachIndexed { index, title ->
                    FilterChip(selected = tab == index, onClick = { tab = index }, label = { Text(title) })
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                when (tab) {
                    0 -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val isBookmarked = state.bookmarks.any { it.pageIndex == state.currentPage && it.kind == BookmarkKind.BOOKMARK }
                            val isImportant = state.bookmarks.any { it.pageIndex == state.currentPage && it.kind == BookmarkKind.IMPORTANT_PAGE }
                            if (!isBookmarked) OutlinedButton(onClick = onToggleBookmark) { Text(str("Add bookmark")) }
                            if (!isImportant) OutlinedButton(onClick = onToggleImportant) { Text(str("Mark as important")) }
                        }
                        Spacer(Modifier.height(6.dp))
                        if (state.bookmarks.isEmpty()) {
                            Text(str("No bookmarks yet"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 20.dp))
                        } else {
                            state.bookmarks.forEach { b ->
                                StudyRow(
                                    title = b.label.ifBlank { str("Page %1\$d", b.pageIndex + 1) },
                                    subtitle = str("Page %1\$d", b.pageIndex + 1) + " · " + if (b.kind == BookmarkKind.IMPORTANT_PAGE) str("Important pages") else str("Bookmarks"),
                                    onClick = { onJumpToPage(b.pageIndex) },
                                    onDelete = { onDeleteBookmark(b.id) },
                                )
                            }
                        }
                    }
                    1 -> {
                        OutlinedButton(onClick = onAddNote) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str("Add note"))
                        }
                        Spacer(Modifier.height(6.dp))
                        if (state.notes.isEmpty()) {
                            Text(str("No notes yet"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 20.dp))
                        } else {
                            state.notes.forEach { note ->
                                StudyRow(
                                    title = note.title,
                                    subtitle = (note.pageIndex?.let { str("Page %1\$d", it + 1) + " · " } ?: "") + note.body.take(100),
                                    onClick = { note.pageIndex?.let(onJumpToPage) },
                                    onDelete = { onDeleteNote(note.id) },
                                )
                            }
                        }
                    }
                    2 -> {
                        if (state.highlights.isEmpty()) {
                            Text(str("No highlights yet"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 20.dp))
                        } else {
                            state.highlights.forEach { h ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { onJumpToPage(h.pageIndex) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(Color(h.colorArgb.toInt())))
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(h.text.ifBlank { str("Highlight") }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(str("Page %1\$d", h.pageIndex + 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { onDeleteHighlight(h.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        }
                    }
                    3 -> {
                        OutlinedButton(onClick = onAddFlashcard) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str("Create flashcard"))
                        }
                        Spacer(Modifier.height(6.dp))
                        if (state.flashcards.isEmpty()) {
                            Text(str("No flashcards yet"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 20.dp))
                        } else {
                            state.flashcards.forEach { card ->
                                StudyRow(
                                    title = card.front,
                                    subtitle = card.back.ifBlank { "—" } + " · " + (if (card.dueAt <= System.currentTimeMillis()) str("Due") else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(card.dueAt))),
                                    onClick = { card.pageIndex?.let(onJumpToPage) },
                                    onDelete = { onDeleteFlashcard(card.id) },
                                )
                            }
                        }
                    }
                    else -> {
                        Text(str("Read aloud"), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            str("Select text in the document, then tap Read aloud. Speech uses the device's offline text-to-speech engine when available."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("${str("Reading speed")}: ${"%.2f".format(Locale.US, state.ttsRate)}×", style = MaterialTheme.typography.bodyMedium)
                        Slider(value = state.ttsRate, onValueChange = onRateChange, valueRange = 0.5f..2f, modifier = Modifier.fillMaxWidth())
                        if (state.ttsSpeaking) {
                            OutlinedButton(onClick = onStopSpeech) {
                                Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str("Stop reading"))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StudyRow(title: String, subtitle: String, onClick: () -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onDelete) { Icon(Icons.Outlined.DeleteOutline, contentDescription = str("Delete"), modifier = Modifier.size(19.dp)) }
    }
}

// -------------------------------------------------------------------------------------------
// Dialogs
// -------------------------------------------------------------------------------------------

@Composable
fun NoteEditorDialog(
    initialTitle: String,
    initialBody: String,
    pageIndex: Int?,
    confirmLabel: String = str("Save"),
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var body by remember { mutableStateOf(initialBody) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (pageIndex != null) str("Note") + " · " + str("Page %1\$d", pageIndex + 1) else str("Note")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(200) }, label = { Text(str("Note title")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = body, onValueChange = { body = it.take(20_000) }, label = { Text(str("Write a note…")) }, minLines = 4, maxLines = 10, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, body) }, enabled = title.isNotBlank() || body.isNotBlank()) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}

@Composable
fun FlashcardDialog(
    initialFront: String,
    initialBack: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var front by remember { mutableStateOf(initialFront) }
    var back by remember { mutableStateOf(initialBack) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("Create flashcard")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = front, onValueChange = { front = it.take(2000) }, label = { Text(str("Flashcard front")) }, minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = back, onValueChange = { back = it.take(4000) }, label = { Text(str("Flashcard back")) }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onSave(front.trim(), back.trim()) }, enabled = front.isNotBlank()) { Text(str("Save flashcard")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}

@Composable
fun AnnotationDialogHost(request: AnnotationDialogRequest, onDismiss: () -> Unit, onSticky: (String) -> Unit, onTextBox: (String) -> Unit, onStamp: (String) -> Unit) {
    when (request) {
        is AnnotationDialogRequest.Sticky -> TextInputDialog(
            title = str("Sticky note"), label = str("Sticky note text"), initial = request.initialText, confirmLabel = str("Save"),
            onConfirm = onSticky, onDismiss = onDismiss, singleLine = false, minLines = 3,
        )
        is AnnotationDialogRequest.TextBox -> TextInputDialog(
            title = str("Text box"), label = str("Type text…"), initial = request.initialText, confirmLabel = str("Save"),
            onConfirm = onTextBox, onDismiss = onDismiss, singleLine = false, minLines = 3,
        )
        is AnnotationDialogRequest.Stamp -> TextInputDialog(
            title = str("Stamp"), label = str("Stamp text"), initial = "REVIEWED", confirmLabel = str("Apply"),
            onConfirm = onStamp, onDismiss = onDismiss, singleLine = true,
        )
    }
}

@Composable
fun SignatureDialog(onUse: (ByteArray, Int, Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val savedFile = remember { File(context.filesDir, "pulp_signature.png") }
    val savedBytes = remember { if (savedFile.exists()) runCatching { savedFile.readBytes() }.getOrNull() else null }
    val savedImage = remember(savedBytes) {
        savedBytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
    }
    var captureRequest by remember { mutableStateOf(0) }
    var hasStrokes by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("Signature")) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(str("Draw your signature"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SignaturePad(
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                    captureRequest = captureRequest,
                    onStrokesChanged = { hasStrokes = it },
                    onCaptured = { bytes, w, h ->
                        runCatching { savedFile.writeBytes(bytes) }
                        onUse(bytes, w, h)
                    },
                )
                if (savedImage != null && savedBytes != null) {
                    Text(str("Saved signature"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(shape = RoundedCornerShape(10.dp), color = Color.White, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                        Image(bitmap = savedImage, contentDescription = str("Saved signature"), contentScale = ContentScale.Fit, modifier = Modifier.padding(4.dp))
                    }
                    OutlinedButton(onClick = {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(savedBytes, 0, savedBytes.size, bounds)
                        if (bounds.outWidth > 0 && bounds.outHeight > 0) onUse(savedBytes, bounds.outWidth, bounds.outHeight)
                    }, modifier = Modifier.fillMaxWidth()) { Text(str("Use signature")) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { captureRequest++ }, enabled = hasStrokes) { Text(str("Use signature")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}
