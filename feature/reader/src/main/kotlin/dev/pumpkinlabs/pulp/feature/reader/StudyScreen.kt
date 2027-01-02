package dev.pumpkinlabs.pulp.feature.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.FlashcardRating
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpPill
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.i18n.PulpStrings
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Study tools: notes, spaced-repetition flashcards, session statistics and exports. */
@Composable
fun StudyScreen(
    documentId: String?,
    onBack: () -> Unit,
    viewModel: StudyViewModel = viewModel(key = "study-${documentId ?: "all"}", factory = StudyViewModel.factory(documentId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var toast by remember { mutableStateOf<String?>(null) }

    BackHandler {
        when {
            state.reviewing -> viewModel.closeReview()
            state.cardDialogOpen -> viewModel.closeCardDialog()
            state.noteDialogOpen -> viewModel.closeNoteDialog()
            else -> onBack()
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1800)
            toast = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("study_root"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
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
                        testTag = "study_back",
                        palette = palette,
                        onClick = onBack,
                        size = 36.dp,
                    )
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(
                            text = state.documentTitle.ifBlank { strings.studyTitle },
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.chromeInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = strings.studyDueLabel(state.dueCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PulpPill(
                    text = strings.studyCardsTab,
                    selected = state.tab == StudyTab.CARDS,
                    onClick = { viewModel.setTab(StudyTab.CARDS) },
                    testTag = "study_tab_cards",
                )
                PulpPill(
                    text = strings.studyNotesTab,
                    selected = state.tab == StudyTab.NOTES,
                    onClick = { viewModel.setTab(StudyTab.NOTES) },
                    testTag = "study_tab_notes",
                )
                PulpPill(
                    text = strings.studyStatsTab,
                    selected = state.tab == StudyTab.STATS,
                    onClick = { viewModel.setTab(StudyTab.STATS) },
                    testTag = "study_tab_stats",
                )
                PulpPill(
                    text = strings.studyExportTab,
                    selected = state.tab == StudyTab.EXPORT,
                    onClick = { viewModel.setTab(StudyTab.EXPORT) },
                    testTag = "study_tab_export",
                )
            }
            when (state.tab) {
                StudyTab.CARDS -> CardsTab(
                    state = state,
                    strings = strings,
                    palette = palette,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    onReview = viewModel::startReview,
                    onAdd = viewModel::openCardDialog,
                    onDelete = viewModel::deleteCard,
                )
                StudyTab.NOTES -> NotesTab(
                    state = state,
                    strings = strings,
                    palette = palette,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    onAdd = viewModel::openNoteDialog,
                    onDelete = viewModel::deleteNote,
                )
                StudyTab.STATS -> StatsTab(
                    state = state,
                    strings = strings,
                    palette = palette,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                StudyTab.EXPORT -> ExportTab(
                    strings = strings,
                    palette = palette,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    onMarkdown = {
                        scope.launch {
                            val file = runCatching { viewModel.exportMarkdown() }.getOrNull()
                            if (file != null) {
                                shareDocument(context, file, strings.studyExportMd)
                                toast = strings.studyExportDone
                            } else {
                                toast = strings.studyExportEmpty
                            }
                        }
                    },
                    onCsv = {
                        scope.launch {
                            val file = runCatching { viewModel.exportCsv() }.getOrNull()
                            if (file != null) {
                                shareDocument(context, file, strings.studyExportCsv)
                                toast = strings.studyExportDone
                            } else {
                                toast = strings.studyExportEmpty
                            }
                        }
                    },
                )
            }
        }

        if (state.reviewing) {
            ReviewOverlay(
                state = state,
                strings = strings,
                palette = palette,
                onReveal = viewModel::reveal,
                onRate = viewModel::rate,
                intervalFor = viewModel::nextIntervalLabel,
                onClose = viewModel::closeReview,
            )
        }
        if (state.cardDialogOpen) {
            TextEntryDialog(
                title = strings.studyAddCard,
                firstHint = strings.studyCardFront,
                secondHint = strings.studyCardBack,
                firstTag = "study_card_front_input",
                secondTag = "study_card_back_input",
                saveTag = "study_card_save",
                cancelTag = "study_card_cancel",
                strings = strings,
                palette = palette,
                onSave = viewModel::addCard,
                onDismiss = viewModel::closeCardDialog,
            )
        }
        if (state.noteDialogOpen) {
            TextEntryDialog(
                title = strings.studyAddNote,
                firstHint = strings.studyNoteTitle,
                secondHint = strings.studyNoteBody,
                firstTag = "study_note_title_input",
                secondTag = "study_note_body_input",
                saveTag = "study_note_save",
                cancelTag = "study_note_cancel",
                strings = strings,
                palette = palette,
                onSave = viewModel::addNote,
                onDismiss = viewModel::closeNoteDialog,
            )
        }
        val currentToast = toast
        if (currentToast != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 30.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.chromeInk.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 9.dp)
                    .testTag("study_toast"),
            ) {
                Text(
                    text = currentToast,
                    color = palette.chrome,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun CardsTab(
    state: StudyUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    modifier: Modifier = Modifier,
    onReview: () -> Unit,
    onAdd: () -> Unit,
    onDelete: (String) -> Unit,
) {
    Column(modifier = modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = strings.studyDueLabel(state.dueCount),
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
                modifier = Modifier.weight(1f),
            )
            PulpPill(
                text = strings.studyReviewAction,
                selected = true,
                onClick = onReview,
                testTag = "study_review_start",
            )
            PulpPill(
                text = strings.studyAddCard,
                selected = false,
                onClick = onAdd,
                testTag = "study_add_card",
            )
        }
        if (state.cards.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(strings.studyNoCards, style = MaterialTheme.typography.bodyMedium, color = palette.inkMuted)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("study_card_list"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(state.cards, key = { _, card -> card.id }) { index, card ->
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(palette.sheet)
                            .border(1.dp, palette.inkMuted.copy(alpha = 0.14f), shape)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = card.front,
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.ink,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (card.back.isNotBlank()) {
                                Text(
                                    text = card.back,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.inkMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Text(
                                text = strings.num(card.reviews),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.inkMuted,
                                maxLines = 1,
                            )
                        }
                        OfficeIconButton(
                            icon = PulpIcon.TRASH,
                            contentDescription = strings.deleteAction,
                            testTag = "study_card_delete_$index",
                            palette = palette,
                            onClick = { onDelete(card.id) },
                            size = 34.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesTab(
    state: StudyUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    modifier: Modifier = Modifier,
    onAdd: () -> Unit,
    onDelete: (String) -> Unit,
) {
    Column(modifier = modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = strings.studyNotesTab,
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
                modifier = Modifier.weight(1f),
            )
            PulpPill(
                text = strings.studyAddNote,
                selected = false,
                onClick = onAdd,
                testTag = "study_add_note",
            )
        }
        if (state.notes.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(strings.studyNoNotes, style = MaterialTheme.typography.bodyMedium, color = palette.inkMuted)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("study_note_list"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(state.notes, key = { _, note -> note.id }) { index, note ->
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(palette.sheet)
                            .border(1.dp, palette.inkMuted.copy(alpha = 0.14f), shape)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = note.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (note.body.isNotBlank()) {
                                Text(
                                    text = note.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.inkMuted,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (note.chapter.isNotBlank()) {
                                Text(
                                    text = note.chapter,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        OfficeIconButton(
                            icon = PulpIcon.TRASH,
                            contentDescription = strings.deleteAction,
                            testTag = "study_note_delete_$index",
                            palette = palette,
                            onClick = { onDelete(note.id) },
                            size = 34.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsTab(
    state: StudyUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    modifier: Modifier = Modifier,
) {
    val rows = listOf(
        strings.studyTotalLabel to strings.clock(state.stats.totalSeconds.toInt()),
        strings.studyTodayLabel to strings.clock(state.stats.todaySeconds.toInt()),
        strings.studyStreakLabel to strings.daysCount(state.stats.streakDays),
        strings.studyActiveDaysLabel to strings.daysCount(state.stats.activeDays),
        strings.studyCardsLabel to strings.num(state.cards.size),
        strings.studyNotesTab to strings.num(state.notes.size),
    )
    Column(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("study_stats"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rows.forEach { (label, value) ->
            val shape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.sheet)
                    .border(1.dp, palette.inkMuted.copy(alpha = 0.14f), shape)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkMuted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                )
            }
        }
    }
}

@Composable
private fun ExportTab(
    strings: PulpStrings,
    palette: ReadingPalette,
    modifier: Modifier = Modifier,
    onMarkdown: () -> Unit,
    onCsv: () -> Unit,
) {
    Column(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = strings.studyExportHint,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkMuted,
            modifier = Modifier.fillMaxWidth(),
        )
        PulpPill(
            text = strings.studyExportMd,
            selected = true,
            onClick = onMarkdown,
            testTag = "study_export_md",
        )
        PulpPill(
            text = strings.studyExportCsv,
            selected = false,
            onClick = onCsv,
            testTag = "study_export_csv",
        )
    }
}

@Composable
private fun ReviewOverlay(
    state: StudyUiState,
    strings: PulpStrings,
    palette: ReadingPalette,
    onReveal: () -> Unit,
    onRate: (FlashcardRating) -> Unit,
    intervalFor: (FlashcardRating) -> String,
    onClose: () -> Unit,
) {
    val card: Flashcard = state.currentCard ?: return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 22.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.chrome.copy(alpha = 1f))
                .border(1.dp, palette.chromeInk.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                .padding(18.dp)
                .testTag("study_review_card"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.studyCardProgress(state.reviewIndex + 1, state.reviewQueue.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkMuted,
                    modifier = Modifier.weight(1f),
                )
                OfficeIconButton(
                    icon = PulpIcon.CLOSE,
                    contentDescription = strings.closeAction,
                    testTag = "study_review_close",
                    palette = palette,
                    onClick = onClose,
                    size = 34.dp,
                )
            }
            Text(
                text = card.front,
                style = MaterialTheme.typography.titleMedium,
                color = palette.chromeInk,
                modifier = Modifier.fillMaxWidth().testTag("study_card_front"),
            )
            if (state.reviewRevealed) {
                Text(
                    text = card.back.ifBlank { "—" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkMuted,
                    modifier = Modifier.fillMaxWidth().testTag("study_card_back"),
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PulpPill(
                            text = "${strings.studyRateAgain} ${intervalFor(FlashcardRating.AGAIN)}",
                            selected = false,
                            onClick = { onRate(FlashcardRating.AGAIN) },
                            testTag = "study_rate_again",
                            modifier = Modifier.weight(1f),
                        )
                        PulpPill(
                            text = "${strings.studyRateHard} ${intervalFor(FlashcardRating.HARD)}",
                            selected = false,
                            onClick = { onRate(FlashcardRating.HARD) },
                            testTag = "study_rate_hard",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PulpPill(
                            text = "${strings.studyRateGood} ${intervalFor(FlashcardRating.GOOD)}",
                            selected = false,
                            onClick = { onRate(FlashcardRating.GOOD) },
                            testTag = "study_rate_good",
                            modifier = Modifier.weight(1f),
                        )
                        PulpPill(
                            text = "${strings.studyRateEasy} ${intervalFor(FlashcardRating.EASY)}",
                            selected = false,
                            onClick = { onRate(FlashcardRating.EASY) },
                            testTag = "study_rate_easy",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                PulpPill(
                    text = strings.studyRevealAction,
                    selected = true,
                    onClick = onReveal,
                    testTag = "study_reveal",
                )
            }
        }
    }
}

@Composable
private fun TextEntryDialog(
    title: String,
    firstHint: String,
    secondHint: String,
    firstTag: String,
    secondTag: String,
    saveTag: String,
    cancelTag: String,
    strings: PulpStrings,
    palette: ReadingPalette,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.chrome.copy(alpha = 1f))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(18.dp)
                .testTag("study_dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = palette.chromeInk,
            )
            EntryField(
                value = first,
                hint = firstHint,
                tag = firstTag,
                palette = palette,
                focusRequester = focusRequester,
                onChange = { first = it },
            )
            EntryField(value = second, hint = secondHint, tag = secondTag, palette = palette, onChange = { second = it })
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PulpPill(
                    text = strings.cancelAction,
                    selected = false,
                    onClick = onDismiss,
                    testTag = cancelTag,
                    modifier = Modifier.weight(1f),
                )
                PulpPill(
                    text = strings.saveAction,
                    selected = true,
                    onClick = { onSave(first, second) },
                    testTag = saveTag,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun EntryField(
    value: String,
    hint: String,
    tag: String,
    palette: ReadingPalette,
    focusRequester: FocusRequester? = null,
    onChange: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.chromeInk.copy(alpha = 0.06f))
            .border(1.dp, palette.chromeInk.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 2.dp),
    ) {
        if (value.isEmpty()) {
            Text(
                text = hint,
                color = palette.inkMuted.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = TextStyle(color = palette.chromeInk, fontSize = 15.sp),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .testTag(tag),
        )
    }
}
