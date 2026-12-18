package dev.pumpkinlabs.pulp.feature.studio.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.i18n.str

@Composable
fun DocumentChips(
    documents: List<DocumentSummary>,
    selectedId: String?,
    onSelect: (String?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PulpChip(str("General"), selected = selectedId == null, onClick = { onSelect(null) })
        documents.forEach { doc ->
            PulpChip(doc.title.take(24), selected = selectedId == doc.id, onClick = { onSelect(doc.id) })
        }
    }
}

@Composable
fun NoteEditDialog(
    existing: StudyNote?,
    documents: List<DocumentSummary>,
    initialDocumentId: String? = existing?.documentId,
    initialPageIndex: Int? = existing?.pageIndex,
    onSave: (StudyNote) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var body by remember { mutableStateOf(existing?.body.orEmpty()) }
    var chapter by remember { mutableStateOf(existing?.chapter.orEmpty()) }
    var tagsText by remember { mutableStateOf(existing?.tags?.joinToString(", ").orEmpty()) }
    var documentId by remember { mutableStateOf(initialDocumentId) }
    var pageText by remember { mutableStateOf(initialPageIndex?.let { (it + 1).toString() } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) str("Add note") else str("Edit note")) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(200) }, label = { Text(str("Note title")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = body, onValueChange = { body = it.take(20_000) }, label = { Text(str("Write a note…")) }, minLines = 3, maxLines = 7, modifier = Modifier.fillMaxWidth())
                Text(str("Collection") + " / " + str("Document"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                DocumentChips(documents, documentId) { documentId = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pageText, onValueChange = { pageText = it.filter { c -> c.isDigit() }.take(6) },
                        label = { Text(str("Page number")) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedTextField(
                        value = chapter, onValueChange = { chapter = it.take(120) },
                        label = { Text(str("Chapter")) }, singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                    )
                }
                OutlinedTextField(
                    value = tagsText, onValueChange = { tagsText = it.take(300) }, label = { Text(str("Tags") + " (a, b)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val now = System.currentTimeMillis()
                    onSave(
                        StudyNote(
                            id = existing?.id ?: "",
                            documentId = documentId,
                            pageIndex = pageText.toIntOrNull()?.let { (it - 1).coerceAtLeast(0) },
                            chapter = chapter.trim(),
                            title = title.trim().ifBlank { "Untitled note" },
                            body = body.trim(),
                            tags = tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                            createdAt = existing?.createdAt ?: now,
                            updatedAt = now,
                        ),
                    )
                },
                enabled = title.isNotBlank() || body.isNotBlank(),
            ) { Text(str("Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}

@Composable
fun FlashcardEditDialog(
    existing: Flashcard?,
    documents: List<DocumentSummary>,
    onSave: (Flashcard) -> Unit,
    onDismiss: () -> Unit,
) {
    var front by remember { mutableStateOf(existing?.front.orEmpty()) }
    var back by remember { mutableStateOf(existing?.back.orEmpty()) }
    var tagsText by remember { mutableStateOf(existing?.tags?.joinToString(", ").orEmpty()) }
    var documentId by remember { mutableStateOf(existing?.documentId) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) str("Create flashcard") else str("Edit")) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = front, onValueChange = { front = it.take(2000) }, label = { Text(str("Flashcard front")) }, minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = back, onValueChange = { back = it.take(4000) }, label = { Text(str("Flashcard back")) }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
                DocumentChips(documents, documentId) { documentId = it }
                OutlinedTextField(value = tagsText, onValueChange = { tagsText = it.take(300) }, label = { Text(str("Tags") + " (a, b)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val now = System.currentTimeMillis()
                    onSave(
                        Flashcard(
                            id = existing?.id ?: "",
                            documentId = documentId,
                            pageIndex = existing?.pageIndex,
                            front = front.trim(),
                            back = back.trim(),
                            tags = tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                            createdAt = existing?.createdAt ?: now,
                            updatedAt = now,
                            dueAt = existing?.dueAt ?: now,
                            intervalDays = existing?.intervalDays ?: 0f,
                            ease = existing?.ease ?: 2.5f,
                            reviews = existing?.reviews ?: 0,
                            lapses = existing?.lapses ?: 0,
                            lastReviewedAt = existing?.lastReviewedAt,
                        ),
                    )
                },
                enabled = front.isNotBlank(),
            ) { Text(str("Save flashcard")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("Cancel")) } },
    )
}
