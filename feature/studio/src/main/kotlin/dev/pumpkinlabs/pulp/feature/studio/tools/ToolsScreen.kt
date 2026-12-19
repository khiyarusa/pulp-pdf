package dev.pumpkinlabs.pulp.feature.studio.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.automirrored.outlined.ArrowRight
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pumpkinlabs.pulp.core.common.model.DocumentMode
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PulpMark
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.components.pulpClickable
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import kotlinx.coroutines.flow.flowOf

data class ToolDestination(val id: String, val title: String, val body: String, val needsDocument: Boolean, val icon: ImageVector)

val PULP_TOOLS: List<ToolDestination> = listOf(
    ToolDestination("study", "Study dashboard", "Notes, highlights, important pages, flashcards and reading progress in one calm workspace.", false, Icons.Outlined.AutoStories),
    ToolDestination("pages", "Page Studio", "Organize pages: reorder, rotate, duplicate, delete, crop, insert blank pages, PDFs or images, add page numbers and watermarks.", true, Icons.Outlined.Description),
    ToolDestination("ocr", "OCR & searchable PDF", "Recognize scanned pages offline in Persian, English, Arabic, Japanese and Korean. Export a searchable PDF copy.", true, Icons.Outlined.DocumentScanner),
    ToolDestination("forms", "Forms", "Inspect and fill AcroForm text fields, checkboxes, radio buttons and choice lists. Save filled or flattened copies.", true, Icons.Outlined.Description),
    ToolDestination("redact", "Redaction", "Mark areas and export a genuinely redacted, image-only PDF whose original text and vectors are removed.", true, Icons.Outlined.Security),
    ToolDestination("convert", "Compress & extract", "Extract text, extract embedded images as a ZIP, or create a rasterized compressed copy.", true, Icons.Outlined.Tune),
    ToolDestination("metadata", "Metadata & security", "Edit document metadata and export encrypted AES-256 copies with configurable permissions.", true, Icons.Outlined.Lock),
    ToolDestination("images-to-pdf", "Images to PDF", "Turn images from your device into a clean PDF, entirely offline.", false, Icons.Outlined.Image),
    ToolDestination("backup", "Backup & Restore", "Internal recovery snapshots, verified .pulpbackup packages, optional AES-256-GCM encryption and selective restore.", false, Icons.Outlined.Backup),
)

@Composable
fun ToolsScreen(onOpenTool: (ToolDestination) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PulpTopBar(
            title = str("Tools"),
            titleContent = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PulpMark(size = 34.dp)
                    Column {
                        Text(str("Tools"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(str("Everything runs offline on this device"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(156.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(PULP_TOOLS, key = { it.id }) { tool ->
                ToolCard(tool) { onOpenTool(tool) }
            }
        }
    }
}

@Composable
private fun ToolCard(tool: ToolDestination, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().pulpClickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier.size(42.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(tool.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(str(tool.title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(str(tool.body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun DocumentPickerScreen(title: String, subtitle: String, onBack: () -> Unit, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val graph = remember { PulpGraph.get(context) }
    val docsFlow = remember { graph.documents.observeActive() }
    val docs by docsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PulpTopBar(title = str(title), subtitle = str(subtitle), onBack = onBack)
        if (docs.isEmpty()) {
            EmptyState(Icons.Outlined.Description, str("No documents yet"), str("Add a PDF from the Library first."), modifier = Modifier.fillMaxSize())
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(docs, key = { it.id }) { doc ->
                    DocumentPickRow(doc) { onPick(doc.id) }
                }
            }
        }
    }
}

@Composable
private fun DocumentPickRow(doc: DocumentSummary, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().pulpClickable(onClick = onClick)) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    str("%1\$d pages", doc.pageCount) + " · " + (if (doc.mode == DocumentMode.MANAGED) str("Managed copy") else str("Reference file")) + (if (doc.isEncrypted) " · " + str("Password protected") else ""),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.ArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
