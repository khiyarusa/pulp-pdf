package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.rust.CodeTokenKind
import dev.pumpkinlabs.pulp.core.rust.JsonOutlineKind
import dev.pumpkinlabs.pulp.core.rust.JsonOutlineNodeRecord
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette

/** Syntax-highlighted text viewer with line numbers and a JSON tree mode for JSON documents. */
@Composable
fun CodeScreen(
    documentId: String,
    onBack: () -> Unit,
    viewModel: CodeViewModel = viewModel(key = "code-$documentId", factory = CodeViewModel.factory(documentId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val highlighted = remember(state.lines, palette) { highlightLines(state, palette) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("code_root"),
    ) {
        val error = state.error
        when {
            error != null -> ReflowErrorState(
                error = error,
                strings = strings,
                palette = palette,
                onRetry = viewModel::retry,
                onBack = onBack,
            )
            state.loading -> ReflowLoadingState(strings, palette)
            else -> {
                Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    OfficeBar(
                        palette = palette,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OfficeIconButton(
                                icon = PulpIcon.BACK,
                                contentDescription = strings.backAction,
                                testTag = "code_back",
                                palette = palette,
                                onClick = onBack,
                                size = 36.dp,
                            )
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = state.document?.title ?: strings.codeWord,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.chromeInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${state.language.uppercase()} · ${strings.linesCount(state.lines.size)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (state.tree.isNotEmpty()) {
                                PulpPill(
                                    text = if (state.treeMode) strings.codeTextAction else strings.jsonTreeAction,
                                    selected = state.treeMode,
                                    onClick = viewModel::toggleTree,
                                    testTag = "code_tree",
                                )
                            }
                        }
                    }
                    if (state.lines.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.emptyCode,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkMuted,
                            )
                        }
                    } else if (state.treeMode && state.tree.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("code_json_tree"),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(state.tree) { index, node ->
                                JsonNodeRow(index = index, node = node, palette = palette)
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("code_lines"),
                        ) {
                            itemsIndexed(highlighted) { index, line ->
                                CodeLineRow(index = index, line = line, palette = palette)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun highlightLines(state: CodeUiState, palette: ReadingPalette): List<AnnotatedString> =
    state.lines.map { line ->
        buildAnnotatedString {
            for (token in line.tokens) {
                withStyle(SpanStyle(color = codeTokenColor(token.kind, palette))) {
                    append(token.text)
                }
            }
        }
    }

private fun codeTokenColor(kind: CodeTokenKind, palette: ReadingPalette): Color = when (kind) {
    CodeTokenKind.PLAIN -> palette.ink
    CodeTokenKind.KEYWORD -> palette.accent
    CodeTokenKind.STRING -> if (palette.isDark) Color(0xFF9AD08A) else Color(0xFF2E7D32)
    CodeTokenKind.NUMBER -> if (palette.isDark) Color(0xFFE6B46A) else Color(0xFFB45309)
    CodeTokenKind.COMMENT -> palette.inkMuted
    CodeTokenKind.KEY -> if (palette.isDark) Color(0xFF7FC4E8) else Color(0xFF1565C0)
    CodeTokenKind.TAG -> palette.accent
    CodeTokenKind.ATTRIBUTE -> if (palette.isDark) Color(0xFFD9A6E8) else Color(0xFF7B1FA2)
}

@Composable
private fun CodeLineRow(index: Int, line: AnnotatedString, palette: ReadingPalette) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = (index + 1).toString(),
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted.copy(alpha = 0.75f),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 1,
                modifier = Modifier.width(38.dp).padding(end = 6.dp),
            )
            Text(
                text = line,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = palette.ink,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun JsonNodeRow(index: Int, node: JsonOutlineNodeRecord, palette: ReadingPalette) {
    val indent = (node.depth.toInt().coerceIn(0, 12) * 14).dp
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = indent, top = 2.dp, bottom = 2.dp, end = 4.dp)
                .testTag("code_node_$index"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = node.key,
                style = MaterialTheme.typography.bodySmall,
                color = palette.accent,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = jsonKindLabel(node.kind),
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                maxLines = 1,
            )
            Text(
                text = node.summary,
                style = MaterialTheme.typography.bodySmall,
                color = palette.ink,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun jsonKindLabel(kind: JsonOutlineKind): String = when (kind) {
    JsonOutlineKind.OBJECT -> "{ }"
    JsonOutlineKind.ARRAY -> "[ ]"
    JsonOutlineKind.STRING -> "str"
    JsonOutlineKind.NUMBER -> "num"
    JsonOutlineKind.BOOL -> "bool"
    JsonOutlineKind.NULL -> "null"
}
