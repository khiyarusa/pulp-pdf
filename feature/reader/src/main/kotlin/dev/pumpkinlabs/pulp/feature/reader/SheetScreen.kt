package dev.pumpkinlabs.pulp.feature.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.text.asTextDirection
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette

@Composable
fun SheetScreen(
    documentId: String,
    onBack: () -> Unit,
    initialSheet: Int? = null,
    viewModel: SheetViewModel = viewModel(key = "sheet-$documentId", factory = SheetViewModel.factory(documentId, initialSheet)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("sheet_root"),
    ) {
        val error = state.error
        val book = state.book
        when {
            error != null -> ReflowErrorState(
                error = error,
                strings = strings,
                palette = palette,
                onRetry = viewModel::retry,
                onBack = onBack,
            )
            state.loading || book == null -> ReflowLoadingState(strings, palette)
            else -> {
                val sheet = state.current
                val rows = sheet?.rows.orEmpty()
                val columns = remember(rows) { rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1 }
                val header = rows.firstOrNull()
                val bodyRows = if (rows.isEmpty()) emptyList() else rows.drop(1)
                val headerScroll = rememberScrollState()

                Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    OfficeBar(
                        palette = palette,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OfficeIconButton(PulpIcon.BACK, strings.backAction, "sheet_back", palette, onBack, size = 36.dp)
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = state.document?.title ?: book.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val uiDir = LocalLayoutDirection.current
                                Text(
                                    text = "\u2068${sheet?.name.orEmpty()}\u2069 · ${strings.sheetsCount(book.sheets.size)}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        textDirection = uiDir.asTextDirection(),
                                        textAlign = if (uiDir == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
                                    ),
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (book.sheets.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            book.sheets.forEachIndexed { index, item ->
                                PulpPill(
                                    text = item.name,
                                    selected = index == state.sheetIndex,
                                    onClick = { viewModel.selectSheet(index) },
                                    testTag = "sheet_tab_$index",
                                )
                            }
                        }
                    }
                    if (rows.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.emptySheet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkMuted,
                            )
                        }
                    } else {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.sheet)
                                    .border(1.dp, palette.inkMuted.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                                    .testTag("sheet_table"),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(palette.accent.copy(alpha = 0.12f))
                                        .horizontalScroll(headerScroll),
                                ) {
                                    SheetIndexCell("#", palette, 44.dp)
                                    for (c in 0 until columns) {
                                        SheetCell(header?.getOrNull(c).orEmpty(), palette, 128.dp, bold = true)
                                    }
                                }
                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth().weight(1f).testTag("sheet_scroll"),
                                ) {
                                    items(count = bodyRows.size) { index ->
                                        val row = bodyRows[index]
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    if (index % 2 == 1) palette.inkMuted.copy(alpha = 0.06f) else Color.Transparent,
                                                )
                                                .horizontalScroll(headerScroll)
                                                .testTag("sheet_row_$index"),
                                        ) {
                                            SheetIndexCell(strings.num(index + 2), palette, 44.dp)
                                            for (c in 0 until columns) {
                                                SheetCell(row.getOrNull(c).orEmpty(), palette, 128.dp, bold = false)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetCell(text: String, palette: ReadingPalette, width: Dp, bold: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        ),
        color = palette.ink,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .width(width)
            .border(0.5.dp, palette.inkMuted.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 8.dp),
    )
}

@Composable
private fun SheetIndexCell(label: String, palette: ReadingPalette, width: Dp) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = palette.inkMuted,
        maxLines = 1,
        modifier = Modifier
            .width(width)
            .border(0.5.dp, palette.inkMuted.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 8.dp),
    )
}
