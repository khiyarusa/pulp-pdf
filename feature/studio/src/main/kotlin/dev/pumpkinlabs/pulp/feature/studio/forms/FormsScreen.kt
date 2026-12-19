package dev.pumpkinlabs.pulp.feature.studio.forms

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.FormFieldInfo
import dev.pumpkinlabs.pulp.core.common.model.FormFieldKind
import dev.pumpkinlabs.pulp.core.common.model.OpenErrorKind
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.pdf.editor.ExportOutcome
import dev.pumpkinlabs.pulp.core.pdf.engine.PdfOpenException
import dev.pumpkinlabs.pulp.core.ui.components.EmptyState
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.components.PulpTopBar
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FormsUiState(
    val document: DocumentSummary? = null,
    val loading: Boolean = true,
    val passwordRequired: Boolean = false,
    val wrongPassword: Boolean = false,
    val error: String? = null,
    val fields: List<FormFieldInfo> = emptyList(),
    val values: Map<String, String> = emptyMap(),
    val hasSignatures: Boolean = false,
    val exporting: Boolean = false,
    val lastOutcome: ExportOutcome? = null,
    val exportError: String? = null,
    val fillErrors: List<String> = emptyList(),
)

class FormsViewModel(application: Application, private val documentId: String) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    private val _state = MutableStateFlow(FormsUiState())
    val state: StateFlow<FormsUiState> = _state.asStateFlow()
    private var password: String? = null

    init {
        viewModelScope.launch {
            val doc = graph.documents.getDocument(documentId)
            if (doc == null) {
                _state.update { it.copy(loading = false, error = "Document not found") }
                return@launch
            }
            _state.update { it.copy(document = doc) }
            if (doc.isEncrypted) _state.update { it.copy(loading = false, passwordRequired = true) } else inspect(null)
        }
    }

    fun submitPassword(pwd: String) {
        _state.update { it.copy(loading = true, wrongPassword = false) }
        inspect(pwd)
    }

    private fun inspect(pwd: String?) {
        viewModelScope.launch {
            val doc = _state.value.document ?: return@launch
            try {
                val source = graph.documents.resolveSource(doc)
                val inspection = withContext(Dispatchers.IO) { graph.documentEditor.inspectForms(source, pwd) }
                password = pwd
                val values = HashMap<String, String>()
                for (f in inspection.fields) {
                    when (f.kind) {
                        FormFieldKind.CHECKBOX -> values[f.name] = if (f.value == "checked") "true" else "false"
                        FormFieldKind.TEXT, FormFieldKind.RADIO, FormFieldKind.COMBOBOX, FormFieldKind.LISTBOX -> values[f.name] = f.value
                        else -> Unit
                    }
                }
                withContext(Dispatchers.IO) {
                    graph.documents.setStructureFlags(documentId, inspection.hasForms, inspection.hasSignatures)
                }
                _state.update {
                    it.copy(
                        loading = false, passwordRequired = false, wrongPassword = false, error = null,
                        fields = inspection.fields, values = values, hasSignatures = inspection.hasSignatures,
                    )
                }
            } catch (e: PdfOpenException) {
                if (e.kind == OpenErrorKind.INVALID_PASSWORD || e.kind == OpenErrorKind.PASSWORD_REQUIRED) {
                    _state.update { it.copy(loading = false, passwordRequired = true, wrongPassword = e.kind == OpenErrorKind.INVALID_PASSWORD) }
                } else {
                    _state.update { it.copy(loading = false, passwordRequired = false, error = e.message) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: "Could not inspect forms") }
            }
        }
    }

    fun setValue(name: String, value: String) = _state.update { it.copy(values = it.values + (name to value)) }

    fun export(uri: Uri, flatten: Boolean) {
        val doc = _state.value.document ?: return
        if (_state.value.exporting) return
        viewModelScope.launch {
            _state.update { it.copy(exporting = true, exportError = null) }
            try {
                val outcome = graph.exports.fillForm(doc, _state.value.values, flatten, uri, password)
                _state.update { it.copy(exporting = false, lastOutcome = outcome) }
            } catch (e: Exception) {
                _state.update { it.copy(exporting = false, exportError = e.message ?: "Export failed") }
            }
        }
    }

    fun clearOutcome() = _state.update { it.copy(lastOutcome = null) }
    fun clearExportError() = _state.update { it.copy(exportError = null) }

    companion object {
        fun factory(application: Application, documentId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = FormsViewModel(application, documentId) as T
        }
    }
}

@Composable
fun FormsScreen(documentId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: FormsViewModel = viewModel(key = "forms-$documentId", factory = FormsViewModel.factory(app, documentId))
    val state by vm.state.collectAsStateWithLifecycle()
    var flattenMode by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.export(uri, flattenMode)
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            PulpTopBar(title = str("Forms"), subtitle = state.document?.title, onBack = onBack)
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.passwordRequired -> UnlockForms(state.wrongPassword, vm::submitPassword)
                state.error != null -> EmptyState(Icons.Outlined.Description, str("This document could not be opened"), state.error ?: "", modifier = Modifier.fillMaxSize())
                state.fields.isEmpty() -> EmptyState(
                    icon = Icons.Outlined.Description,
                    title = str("No fillable form fields"),
                    body = str("This PDF does not contain AcroForm text fields, checkboxes, radio buttons or choice lists."),
                    modifier = Modifier.fillMaxSize(),
                )
                else -> Column(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.hasSignatures) {
                            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.fillMaxWidth()) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        str("This document contains digital signature fields. Saving a filled copy creates a new file and does not preserve the cryptographic validity of existing signatures."),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                        Text(
                            str("Fill the form fields below, then save a new copy. Pulp never modifies the source PDF."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        state.fields.forEach { field ->
                            FormFieldCard(field, state.values[field.name].orEmpty()) { value -> vm.setValue(field.name, value) }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(onClick = {
                                flattenMode = false
                                exportLauncher.launch(safeFormName(state.document?.title) + "-filled.pdf")
                            }, enabled = !state.exporting, modifier = Modifier.weight(1f)) { Text(str("Save filled copy")) }
                            Button(onClick = {
                                flattenMode = true
                                exportLauncher.launch(safeFormName(state.document?.title) + "-flattened.pdf")
                            }, enabled = !state.exporting, modifier = Modifier.weight(1f)) {
                                if (state.exporting) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                else Text(str("Save flattened copy"))
                            }
                        }
                    }
                }
            }
        }
    }

    state.lastOutcome?.let { outcome ->
        AlertDialog(
            onDismissRequest = { vm.clearOutcome() },
            title = { Text(str("Export complete")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(str("Forms saved") + (if (flattenMode) " · " + str("Flattened PDF") else ""))
                    outcome.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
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

private fun safeFormName(title: String?): String = (title ?: "document").replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60).ifBlank { "document" }

@Composable
private fun UnlockForms(wrong: Boolean, onSubmit: (String) -> Unit) {
    var pwd by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(str("This PDF is password protected"), style = MaterialTheme.typography.titleLarge)
        if (wrong) Text(str("The password is incorrect"), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
        OutlinedTextField(value = pwd, onValueChange = { pwd = it }, label = { Text(str("Password")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
        Button(onClick = { onSubmit(pwd) }, enabled = pwd.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text(str("Unlock")) }
    }
}

@Composable
private fun FormFieldCard(field: FormFieldInfo, value: String, onChange: (String) -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(field.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (field.pageIndex >= 0) Text(str("Page %1\$d", field.pageIndex + 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (field.required) Text(" · " + str("Required"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                if (field.readOnly) Text(" · " + str("Read-only"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when (field.kind) {
                FormFieldKind.TEXT -> OutlinedTextField(
                    value = value, onValueChange = { onChange(it.take(5000)) }, enabled = !field.readOnly, singleLine = !field.multiline,
                    minLines = if (field.multiline) 2 else 1, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                )
                FormFieldKind.CHECKBOX -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (value == "true") str("Checked") else str("Not checked"), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = value == "true", onCheckedChange = { if (!field.readOnly) onChange(if (it) "true" else "false") }, enabled = !field.readOnly)
                }
                FormFieldKind.RADIO, FormFieldKind.COMBOBOX, FormFieldKind.LISTBOX -> {
                    if (field.options.isEmpty()) {
                        OutlinedTextField(value = value, onValueChange = { onChange(it) }, enabled = !field.readOnly, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                    } else {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            field.options.forEach { option ->
                                PulpChip(option.take(28), selected = value == option, onClick = { if (!field.readOnly) onChange(option) }, enabled = !field.readOnly)
                            }
                        }
                    }
                }
                FormFieldKind.SIGNATURE -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (field.signed) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber, contentDescription = null, tint = if (field.signed) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (field.signed) str("Signed (cryptographic signature field)") else str("Unsigned signature field — not editable as text"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FormFieldKind.UNKNOWN -> Text(value.ifBlank { str("Unsupported field type") }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
