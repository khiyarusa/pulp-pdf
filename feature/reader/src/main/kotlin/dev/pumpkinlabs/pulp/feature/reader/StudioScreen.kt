package dev.pumpkinlabs.pulp.feature.reader

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.export.BlankPageSource
import dev.pumpkinlabs.pulp.core.common.export.NormalizedRect
import dev.pumpkinlabs.pulp.core.common.export.PageSource
import dev.pumpkinlabs.pulp.core.common.model.FormFieldKind
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpIconView
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette
import java.io.File

/** Studio: page plan editing, metadata, encryption, flattening, compression, redaction and forms. */
@Composable
fun StudioScreen(
    documentId: String,
    onBack: () -> Unit,
    viewModel: StudioViewModel = viewModel(key = "studio-$documentId", factory = StudioViewModel.factory(documentId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val context = LocalContext.current

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.addImage(uri.toString(), displayName(context, uri))
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.mergePdf(uri.toString())
    }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("studio_root"),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            OfficeBar(
                palette = palette,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OfficeIconButton(
                        icon = PulpIcon.BACK,
                        contentDescription = strings.backAction,
                        testTag = "studio_back",
                        palette = palette,
                        onClick = onBack,
                        size = 36.dp,
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(
                            text = strings.studioTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.chromeInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOfNotNull(
                                state.document?.title,
                                state.plan?.let { strings.pagesCount(it.pageCount) },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PulpPill(
                    text = strings.studioPagesTab,
                    selected = state.tab == StudioTab.PAGES,
                    onClick = { viewModel.setTab(StudioTab.PAGES) },
                    testTag = "studio_tab_pages",
                )
                PulpPill(
                    text = strings.studioDocTab,
                    selected = state.tab == StudioTab.DOCUMENT,
                    onClick = { viewModel.setTab(StudioTab.DOCUMENT) },
                    testTag = "studio_tab_doc",
                )
                PulpPill(
                    text = strings.studioExportTab,
                    selected = state.tab == StudioTab.EXPORT,
                    onClick = { viewModel.setTab(StudioTab.EXPORT) },
                    testTag = "studio_tab_export",
                )
                PulpPill(
                    text = strings.studioRedactTab,
                    selected = state.tab == StudioTab.REDACT,
                    onClick = { viewModel.setTab(StudioTab.REDACT) },
                    testTag = "studio_tab_redact",
                )
                PulpPill(
                    text = strings.studioFormsTab,
                    selected = state.tab == StudioTab.FORMS,
                    onClick = { viewModel.setTab(StudioTab.FORMS) },
                    testTag = "studio_tab_forms",
                )
            }
            val status = state.status
            if (status != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        modifier = Modifier.weight(1f).testTag("studio_status"),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val file = state.lastFile
                    if (file != null && !state.exporting) {
                        PulpPill(
                            text = strings.studioShare,
                            selected = false,
                            onClick = { shareDocument(context, file, strings.studioShare, mimeFor(file)) },
                            testTag = "studio_share",
                        )
                    }
                }
            }
            val error = state.error
            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).testTag("studio_error"),
                )
            }
            when {
                state.loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(strings.readerLoading, style = MaterialTheme.typography.bodyMedium, color = palette.inkMuted)
                }
                state.passwordRequired -> StudioPasswordPrompt(
                    strings = strings,
                    palette = palette,
                    wrong = state.wrongPassword,
                    onUnlock = viewModel::unlock,
                )
                state.plan == null -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(strings.studioError, style = MaterialTheme.typography.bodyMedium, color = palette.inkMuted)
                }
                else -> when (state.tab) {
                    StudioTab.PAGES -> StudioPagesTab(
                        state = state,
                        strings = strings,
                        palette = palette,
                        viewModel = viewModel,
                        onPickImage = { pickImage.launch(arrayOf("image/*")) },
                        onPickPdf = { pickPdf.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    StudioTab.DOCUMENT -> StudioDocumentTab(
                        state = state,
                        strings = strings,
                        palette = palette,
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    StudioTab.EXPORT -> StudioExportTab(
                        state = state,
                        strings = strings,
                        palette = palette,
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    StudioTab.REDACT -> StudioRedactTab(
                        state = state,
                        strings = strings,
                        palette = palette,
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    StudioTab.FORMS -> StudioFormsTab(
                        state = state,
                        strings = strings,
                        palette = palette,
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioPasswordPrompt(
    strings: PulpStrings,
    palette: ReadingPalette,
    wrong: Boolean,
    onUnlock: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = strings.studioPasswordNeeded,
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
        if (wrong) {
            Text(
                text = strings.passwordWrong,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Box(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            StudioField(
                label = strings.passwordHint,
                value = password,
                onChange = { password = it },
                tag = "studio_password_input",
                palette = palette,
                password = true,
            )
        }
        Box(modifier = Modifier.padding(top = 12.dp)) {
            PulpPill(
                text = strings.unlockAction,
                selected = true,
                onClick = { onUnlock(password) },
                testTag = "studio_unlock",
            )
        }
    }
}

@Composable
private fun StudioPagesTab(
    state: StudioUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    viewModel: StudioViewModel,
    onPickImage: () -> Unit,
    onPickPdf: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val plan = state.plan ?: return
    val selected = state.selected
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PulpPill(
                text = strings.studioRotateRight,
                selected = false,
                onClick = { viewModel.rotateSelected(1) },
                testTag = "studio_rotate_right",
            )
            PulpPill(
                text = strings.studioRotateLeft,
                selected = false,
                onClick = { viewModel.rotateSelected(-1) },
                testTag = "studio_rotate_left",
            )
            PulpPill(
                text = strings.studioDuplicate,
                selected = false,
                onClick = viewModel::duplicateSelected,
                testTag = "studio_duplicate",
            )
            PulpPill(
                text = strings.studioDelete,
                selected = false,
                onClick = viewModel::deleteSelected,
                testTag = "studio_delete",
            )
            PulpPill(
                text = strings.studioMoveEarlier,
                selected = false,
                onClick = { viewModel.moveSelected(-1) },
                testTag = "studio_move_earlier",
            )
            PulpPill(
                text = strings.studioMoveLater,
                selected = false,
                onClick = { viewModel.moveSelected(1) },
                testTag = "studio_move_later",
            )
            PulpPill(
                text = strings.studioExtract,
                selected = false,
                onClick = viewModel::extractSelected,
                testTag = "studio_extract",
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PulpPill(
                text = strings.studioAddBlank,
                selected = false,
                onClick = viewModel::addBlank,
                testTag = "studio_add_blank",
            )
            PulpPill(
                text = strings.studioMergePdf,
                selected = false,
                onClick = onPickPdf,
                testTag = "studio_merge_pdf",
            )
            PulpPill(
                text = strings.studioAddImage,
                selected = false,
                onClick = onPickImage,
                testTag = "studio_add_image",
            )
            if (state.undoPlan != null) {
                PulpPill(
                    text = strings.studioUndo,
                    selected = false,
                    onClick = viewModel::undo,
                    testTag = "studio_undo",
                )
            }
            PulpPill(
                text = strings.studioReset,
                selected = false,
                onClick = viewModel::resetPlan,
                testTag = "studio_reset",
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (selected.isEmpty()) strings.studioSelectHint else strings.studioSelectedCount(selected.size),
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            PulpPill(
                text = strings.studioSaveCopy,
                selected = true,
                onClick = viewModel::saveCopy,
                testTag = "studio_save",
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("studio_page_grid"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(plan.pages, key = { index, _ -> index }) { index, source ->
                StudioPageCard(
                    index = index,
                    source = source,
                    selected = index in selected,
                    strings = strings,
                    palette = palette,
                    viewModel = viewModel,
                    onTap = { viewModel.toggleSelect(index) },
                )
            }
        }
    }
}

@Composable
private fun StudioPageCard(
    index: Int,
    source: PageSource,
    selected: Boolean,
    strings: PulpStrings,
    palette: ReadingPalette,
    viewModel: StudioViewModel,
    onTap: () -> Unit,
) {
    val thumb by produceState<Bitmap?>(initialValue = null, source) { value = viewModel.thumbnail(source) }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .aspectRatio(0.74f)
            .clip(shape)
            .background(palette.sheet)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.accent else palette.inkMuted.copy(alpha = 0.18f),
                shape = shape,
            )
            .clickable(onClick = onTap)
            .testTag("studio_page_$index"),
    ) {
        val bitmap = thumb
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = strings.studioPageLabel(index + 1),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp)
                    .graphicsLayer { rotationZ = (source.rotationDelta % 4) * 90f },
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (source is BlankPageSource) strings.studioBlankPage else strings.imageWord,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkMuted,
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(5.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(palette.chromeInk.copy(alpha = 0.74f))
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            val rotation = ((source.rotationDelta % 4) + 4) % 4
            Text(
                text = if (rotation == 0) strings.num(index + 1) else "${strings.num(index + 1)} · ${strings.num(rotation * 90)}°",
                color = palette.chrome,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
                contentAlignment = Alignment.Center,
            ) {
                PulpIconView(PulpIcon.CHECK, null, tint = Color.White, size = 12.dp, strokeWidth = 2.6f)
            }
        }
    }
}

@Composable
private fun StudioDocumentTab(
    state: StudioUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(strings.studioMetadataTitle, style = MaterialTheme.typography.titleSmall, color = palette.ink)
        StudioField(strings.studioMetaTitleField, state.metaTitle, viewModel::setMetaTitle, "studio_meta_title", palette)
        StudioField(strings.studioMetaAuthorField, state.metaAuthor, viewModel::setMetaAuthor, "studio_meta_author", palette)
        StudioField(strings.studioMetaSubjectField, state.metaSubject, viewModel::setMetaSubject, "studio_meta_subject", palette)
        StudioField(strings.studioMetaKeywordsField, state.metaKeywords, viewModel::setMetaKeywords, "studio_meta_keywords", palette)
        PulpPill(
            text = strings.studioMetaSave,
            selected = true,
            onClick = viewModel::saveMetadata,
            testTag = "studio_meta_save",
        )
        Text(
            text = strings.studioEncryptTitle,
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink,
            modifier = Modifier.padding(top = 8.dp),
        )
        StudioField(strings.studioPasswordUser, state.pwdUser, viewModel::setPwdUser, "studio_pwd_user", palette, password = true)
        StudioField(strings.studioPasswordOwner, state.pwdOwner, viewModel::setPwdOwner, "studio_pwd_owner", palette, password = true)
        PulpPill(
            text = strings.studioEncryptSave,
            selected = false,
            onClick = viewModel::encryptSave,
            testTag = "studio_encrypt_save",
        )
    }
}

@Composable
private fun StudioExportTab(
    state: StudioUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(strings.studioFlattenTitle, style = MaterialTheme.typography.titleSmall, color = palette.ink)
        PulpPill(
            text = strings.studioFlattenSave,
            selected = true,
            onClick = viewModel::flattenSave,
            testTag = "studio_flatten_save",
        )
        Text(
            text = strings.studioExportTitle,
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink,
            modifier = Modifier.padding(top = 8.dp),
        )
        PulpPill(
            text = strings.studioExportText,
            selected = false,
            onClick = viewModel::textSave,
            testTag = "studio_text_save",
        )
        PulpPill(
            text = strings.studioExportImages,
            selected = false,
            onClick = viewModel::imagesZipSave,
            testTag = "studio_images_save",
        )
        Text(
            text = strings.studioCompressTitle,
            style = MaterialTheme.typography.titleSmall,
            color = palette.ink,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(strings.studioCompressDpi, style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (dpi in listOf(100, 150, 200)) {
                PulpPill(
                    text = strings.num(dpi),
                    selected = state.compressDpi == dpi,
                    onClick = { viewModel.setCompressDpi(dpi) },
                    testTag = "studio_compress_dpi_$dpi",
                )
            }
        }
        Text(strings.studioCompressQuality, style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (quality in listOf(60, 72, 85)) {
                PulpPill(
                    text = strings.num(quality),
                    selected = state.compressQuality == quality,
                    onClick = { viewModel.setCompressQuality(quality) },
                    testTag = "studio_compress_q_$quality",
                )
            }
        }
        PulpPill(
            text = strings.studioCompressSave,
            selected = true,
            onClick = viewModel::compressSave,
            testTag = "studio_compress_save",
        )
        val compressResult = state.compressResult
        if (compressResult != null) {
            Text(
                text = compressResult,
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent,
                modifier = Modifier.testTag("studio_compress_result"),
            )
        }
    }
}

@Composable
private fun StudioRedactTab(
    state: StudioUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier,
) {
    val pageCount = state.plan?.pageCount ?: 0
    var draftStart by remember { mutableStateOf<Offset?>(null) }
    var draftEnd by remember { mutableStateOf<Offset?>(null) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OfficeIconButton(
                icon = PulpIcon.CHEVRON_START,
                contentDescription = strings.prevPage,
                testTag = "redact_prev",
                palette = palette,
                onClick = { viewModel.setRedactPage(state.redactPage - 1) },
                enabled = state.redactPage > 0,
            )
            Text(
                text = strings.pageOf(state.redactPage + 1, pageCount.coerceAtLeast(1)),
                style = MaterialTheme.typography.titleSmall,
                color = palette.ink,
                modifier = Modifier.weight(1f).testTag("redact_page_label"),
            )
            OfficeIconButton(
                icon = PulpIcon.CHEVRON_END,
                contentDescription = strings.nextPage,
                testTag = "redact_next",
                palette = palette,
                onClick = { viewModel.setRedactPage(state.redactPage + 1) },
                enabled = state.redactPage < pageCount - 1,
            )
        }
        val preview = state.redactPreview
        val ratio = if (preview != null && preview.width > 0) preview.width.toFloat() / preview.height else 0.707f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.sheet)
                .border(1.dp, palette.inkMuted.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                .onSizeChanged { boxSize = it }
                .pointerInput(boxSize) {
                    detectDragGestures(
                        onDragStart = { start ->
                            draftStart = start
                            draftEnd = start
                        },
                        onDrag = { change, _ ->
                            draftEnd = change.position
                        },
                        onDragEnd = {
                            val start = draftStart
                            val end = draftEnd
                            draftStart = null
                            draftEnd = null
                            if (start != null && end != null && boxSize.width > 0 && boxSize.height > 0) {
                                val rect = normalizedRect(start, end, boxSize)
                                if (rect != null) viewModel.addRedactRegion(rect)
                            }
                        },
                        onDragCancel = {
                            draftStart = null
                            draftEnd = null
                        },
                    )
                }
                .testTag("studio_redact_preview"),
        ) {
            if (preview != null) {
                Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = strings.studioRedactTitle,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dark = Color.Black.copy(alpha = 0.82f)
                val edge = Color(0xFFE53935)
                for (region in state.redactRegions) {
                    val topLeft = Offset(region.left * size.width, region.top * size.height)
                    val boxSizePx = Size((region.right - region.left) * size.width, (region.bottom - region.top) * size.height)
                    drawRect(color = dark, topLeft = topLeft, size = boxSizePx)
                    drawRect(color = edge, topLeft = topLeft, size = boxSizePx, style = Stroke(width = 2.5f))
                }
                val start = draftStart
                val end = draftEnd
                if (start != null && end != null) {
                    val left = minOf(start.x, end.x)
                    val top = minOf(start.y, end.y)
                    val width = kotlin.math.abs(end.x - start.x)
                    val height = kotlin.math.abs(end.y - start.y)
                    drawRect(color = Color(0xFFE53935).copy(alpha = 0.28f), topLeft = Offset(left, top), size = Size(width, height))
                    drawRect(color = edge, topLeft = Offset(left, top), size = Size(width, height), style = Stroke(width = 2f))
                }
            }
        }
        Text(
            text = strings.studioRedactHint,
            style = MaterialTheme.typography.labelMedium,
            color = palette.inkMuted,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PulpPill(
                text = strings.studioRedactClear,
                selected = false,
                onClick = viewModel::clearRedactRegions,
                testTag = "redact_clear",
            )
            PulpPill(
                text = strings.studioRedactSave,
                selected = true,
                onClick = viewModel::redactExport,
                testTag = "redact_export",
            )
        }
        val result = state.redactResult
        if (result != null) {
            Text(
                text = result,
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent,
                modifier = Modifier.testTag("redact_result"),
            )
        }
    }
}

@Composable
private fun StudioFormsTab(
    state: StudioUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(strings.studioFormsTitle, style = MaterialTheme.typography.titleSmall, color = palette.ink)
        if (!state.formLoaded) {
            Text(strings.readerLoading, style = MaterialTheme.typography.bodyMedium, color = palette.inkMuted)
        } else if (state.formFields.isEmpty()) {
            Text(
                text = strings.studioFormsEmpty,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkMuted,
                modifier = Modifier.testTag("studio_forms_empty"),
            )
        } else {
            state.formFields.forEachIndexed { index, field ->
                val value = state.formValues[field.name].orEmpty()
                if (field.kind == FormFieldKind.CHECKBOX) {
                    val checked = value == "true"
                    PulpPill(
                        text = "${field.name} ${if (checked) "✓" else "—"}",
                        selected = checked,
                        onClick = { viewModel.setFormValue(field.name, if (checked) "false" else "true") },
                        testTag = "studio_form_check_$index",
                    )
                } else {
                    StudioField(
                        label = field.name,
                        value = value,
                        onChange = { viewModel.setFormValue(field.name, it) },
                        tag = "studio_form_input_$index",
                        palette = palette,
                    )
                }
            }
            PulpPill(
                text = strings.studioFormsFlatten,
                selected = state.formFlatten,
                onClick = viewModel::toggleFormFlatten,
                testTag = "studio_form_flatten",
            )
            PulpPill(
                text = strings.studioFormsSave,
                selected = true,
                onClick = viewModel::saveForm,
                testTag = "studio_form_save",
            )
            val result = state.formResult
            if (result != null) {
                Text(
                    text = result,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent,
                    modifier = Modifier.testTag("studio_form_result"),
                )
            }
        }
    }
}

@Composable
internal fun StudioField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    tag: String,
    palette: ReadingPalette,
    password: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.sheet)
                .border(1.dp, palette.inkMuted.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 2.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = palette.ink, fontSize = 15.sp),
                cursorBrush = SolidColor(palette.accent),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag(tag),
            )
        }
    }
}

private fun normalizedRect(start: Offset, end: Offset, size: IntSize): NormalizedRect? {
    if (size.width <= 0 || size.height <= 0) return null
    val left = (minOf(start.x, end.x) / size.width).coerceIn(0f, 1f)
    val right = (maxOf(start.x, end.x) / size.width).coerceIn(0f, 1f)
    val top = (minOf(start.y, end.y) / size.height).coerceIn(0f, 1f)
    val bottom = (maxOf(start.y, end.y) / size.height).coerceIn(0f, 1f)
    if (right - left < 0.01f || bottom - top < 0.01f) return null
    return NormalizedRect(left, top, right, bottom)
}

private fun displayName(context: Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull().orEmpty().ifBlank { "Image" }
}

private fun mimeFor(file: File): String = when (file.extension.lowercase()) {
    "txt" -> "text/plain"
    "zip" -> "application/zip"
    else -> "application/pdf"
}
