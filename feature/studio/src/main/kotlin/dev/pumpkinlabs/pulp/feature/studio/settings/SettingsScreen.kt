package dev.pumpkinlabs.pulp.feature.studio.settings

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.SettingsSuggest
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.common.model.AppPreferences
import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import dev.pumpkinlabs.pulp.core.common.model.ReadingTheme
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = PulpGraph.get(application)
    val preferences: StateFlow<AppPreferences> = graph.settings.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppPreferences())

    fun update(transform: (AppPreferences) -> AppPreferences) {
        viewModelScope.launch { graph.settings.update(transform) }
    }

    /** Persists the preference and resumes the caller only after DataStore has committed it. */
    fun updateThen(transform: (AppPreferences) -> AppPreferences, onCommitted: () -> Unit) {
        viewModelScope.launch {
            graph.settings.update(transform)
            onCommitted()
        }
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(application) as T
        }
    }
}

@Composable
fun SettingsScreen(
    onOpenBackup: () -> Unit,
    onLanguageChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as android.app.Application }
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(app))
    val prefs by vm.preferences.collectAsStateWithLifecycle()
    val reader = prefs.reader

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column {
                Text(str("Settings"), style = MaterialTheme.typography.headlineMedium)
                Text(str("Offline PDF reader, annotation studio & document editor"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SettingsCard(str("Appearance"), Icons.Outlined.Palette) {
                Text(str("Theme"), style = MaterialTheme.typography.labelLarge)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val themes = listOf("system" to str("System"), "light" to str("Light"), "dark" to str("Dark"))
                    themes.forEach { (value, label) ->
                        PulpChip(label, prefs.themeMode == value, { vm.update { it.copy(themeMode = value) } })
                    }
                }
            }
            SettingsCard(str("Language"), Icons.Outlined.Language) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val languages = listOf("system" to str("System"), "en" to "English", "fa" to "فارسی")
                    languages.forEach { (tag, label) ->
                        PulpChip(label, prefs.languageTag == tag, {
                            vm.updateThen({ it.copy(languageTag = tag) }, onCommitted = { onLanguageChange(tag) })
                        })
                    }
                }
                Text(str("Persian uses a full right-to-left layout."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SettingsCard(str("Reading defaults"), Icons.Outlined.SettingsSuggest) {
                Text(str("Layout"), style = MaterialTheme.typography.labelLarge)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PulpChip(str("Continuous"), reader.layoutMode == ReaderLayoutMode.CONTINUOUS, { vm.update { p -> p.copy(reader = p.reader.copy(layoutMode = ReaderLayoutMode.CONTINUOUS)) } })
                    PulpChip(str("Single page"), reader.layoutMode == ReaderLayoutMode.SINGLE_PAGE, { vm.update { p -> p.copy(reader = p.reader.copy(layoutMode = ReaderLayoutMode.SINGLE_PAGE)) } })
                    PulpChip(str("Two-page spread"), reader.layoutMode == ReaderLayoutMode.TWO_PAGE, { vm.update { p -> p.copy(reader = p.reader.copy(layoutMode = ReaderLayoutMode.TWO_PAGE)) } })
                }
                Text(str("Fit"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PulpChip(str("Width"), reader.fitMode == FitMode.WIDTH, { vm.update { p -> p.copy(reader = p.reader.copy(fitMode = FitMode.WIDTH)) } })
                    PulpChip(str("Whole page"), reader.fitMode == FitMode.PAGE, { vm.update { p -> p.copy(reader = p.reader.copy(fitMode = FitMode.PAGE)) } })
                }
                Text(str("Theme"), style = MaterialTheme.typography.labelLarge)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadingTheme.values().forEach { theme ->
                        val label = when (theme) {
                            ReadingTheme.PAPER -> str("Paper"); ReadingTheme.SEPIA -> str("Sepia"); ReadingTheme.NIGHT -> str("Night"); ReadingTheme.BLACK -> str("Black"); ReadingTheme.CUSTOM -> str("Custom color")
                        }
                        PulpChip(label, reader.readingTheme == theme, { vm.update { p -> p.copy(reader = p.reader.copy(readingTheme = theme)) } })
                    }
                }
                SwitchLine(str("Keep screen on while reading"), reader.keepScreenOn) { on -> vm.update { p -> p.copy(reader = p.reader.copy(keepScreenOn = on)) } }
                SwitchLine(str("Tap margins to turn pages"), reader.tapTurnsPage) { on -> vm.update { p -> p.copy(reader = p.reader.copy(tapTurnsPage = on)) } }
            }
            SettingsCard(str("Backup & Restore"), Icons.Outlined.Backup) {
                Text(
                    str("Local snapshots and backup packages never leave your device unless you save them elsewhere yourself. Android cloud backup is disabled."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onOpenBackup) { Text(str("Backup & Restore")) }
            }
            SettingsCard(str("Privacy"), Icons.Outlined.PrivacyTip) {
                Text("Pulp ${PulpGraph.get(context).appVersion} · Pumpkin Labs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    str("Pulp is free, open source (Apache-2.0), ad-free, account-free and fully offline. There are no analytics, trackers, telemetry or cloud services. Documents are processed only on this device."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("github.com/khiyarusa/pulp-pdf", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun SettingsCard(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
