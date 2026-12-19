package dev.pumpkinlabs.pulp.feature.studio.settings

import android.app.Application
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.SettingsSuggest
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import dev.pumpkinlabs.pulp.core.common.annotation.ToolDockConfig
import dev.pumpkinlabs.pulp.core.common.model.AppPreferences
import dev.pumpkinlabs.pulp.core.common.model.FitMode
import dev.pumpkinlabs.pulp.core.common.model.ReaderLayoutMode
import dev.pumpkinlabs.pulp.core.common.model.ReadingTheme
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import dev.pumpkinlabs.pulp.core.ui.components.ColorDot
import dev.pumpkinlabs.pulp.core.ui.components.PulpChip
import dev.pumpkinlabs.pulp.core.ui.components.PulpMark
import dev.pumpkinlabs.pulp.core.ui.i18n.str
import dev.pumpkinlabs.pulp.core.ui.i18n.toolName
import dev.pumpkinlabs.pulp.core.ui.theme.PulpAccents
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingBackdropPresets
import dev.pumpkinlabs.pulp.core.ui.util.Formats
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

private val STUDY_GOALS = listOf(10, 20, 30, 45, 60, 90)

@OptIn(ExperimentalLayoutApi::class)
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
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val pinnedTools = remember(reader.quickTools) { ToolDockConfig.resolve(reader.quickTools) }
    val pinnedNames = remember(pinnedTools) { pinnedTools.map { it.name } }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PulpMark(size = 42.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(str("Settings"), style = MaterialTheme.typography.headlineMedium)
                Text(
                    str("Make Pulp feel like yours — appearance, reading, drawing and study."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SettingsCard(str("Appearance"), Icons.Outlined.Palette) {
                SettingLabel(str("Theme"))
                ChipRow {
                    val themes = listOf("system" to str("System"), "light" to str("Light"), "dark" to str("Dark"))
                    themes.forEach { (value, label) ->
                        PulpChip(label, prefs.themeMode == value, { vm.update { it.copy(themeMode = value) } })
                    }
                }
                SwitchLine(
                    label = str("Dynamic color"),
                    checked = prefs.dynamicColor && dynamicSupported,
                    enabled = dynamicSupported,
                    onChange = { on -> vm.update { it.copy(dynamicColor = on) } },
                )
                Text(
                    if (dynamicSupported) str("Use colors from your wallpaper on Android 12 and newer.")
                    else str("Dynamic color needs Android 12 or newer."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingLabel(str("Accent color"))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    PulpAccents.all.forEach { accent ->
                        val active = prefs.accentTheme == accent.key && !(prefs.dynamicColor && dynamicSupported)
                        Column(
                            modifier = Modifier.width(64.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ColorDot(
                                color = Color(accent.swatch.toInt()),
                                selected = active,
                                onClick = {
                                    // Choosing an accent turns off wallpaper colors so the choice is visible immediately.
                                    vm.update { it.copy(accentTheme = accent.key, dynamicColor = false) }
                                },
                                size = 30.dp,
                                label = str(accent.labelKey),
                            )
                            Text(
                                str(accent.labelKey),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
                SwitchLine(
                    label = str("Pure black dark theme"),
                    checked = prefs.amoledDark,
                    onChange = { on -> vm.update { it.copy(amoledDark = on) } },
                )
                Text(
                    str("AMOLED-friendly black surfaces when the app is in dark mode."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsCard(str("Reading defaults"), Icons.Outlined.SettingsSuggest) {
                SettingLabel(str("Layout"))
                ChipRow {
                    PulpChip(str("Continuous"), reader.layoutMode == ReaderLayoutMode.CONTINUOUS, { vm.update { p -> p.copy(reader = p.reader.copy(layoutMode = ReaderLayoutMode.CONTINUOUS)) } })
                    PulpChip(str("Single page"), reader.layoutMode == ReaderLayoutMode.SINGLE_PAGE, { vm.update { p -> p.copy(reader = p.reader.copy(layoutMode = ReaderLayoutMode.SINGLE_PAGE)) } })
                    PulpChip(str("Two-page spread"), reader.layoutMode == ReaderLayoutMode.TWO_PAGE, { vm.update { p -> p.copy(reader = p.reader.copy(layoutMode = ReaderLayoutMode.TWO_PAGE)) } })
                }
                SettingLabel(str("Fit"))
                ChipRow {
                    PulpChip(str("Width"), reader.fitMode == FitMode.WIDTH, { vm.update { p -> p.copy(reader = p.reader.copy(fitMode = FitMode.WIDTH)) } })
                    PulpChip(str("Whole page"), reader.fitMode == FitMode.PAGE, { vm.update { p -> p.copy(reader = p.reader.copy(fitMode = FitMode.PAGE)) } })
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
                        PulpChip(label, reader.readingTheme == theme, { vm.update { p -> p.copy(reader = p.reader.copy(readingTheme = theme)) } })
                    }
                }
                if (reader.readingTheme == ReadingTheme.CUSTOM) {
                    Spacer(Modifier.height(4.dp))
                    ChipRow {
                        ReadingBackdropPresets.forEach { argb ->
                            ColorDot(
                                color = Color(argb.toInt()),
                                selected = reader.customBackgroundArgb == argb,
                                onClick = { vm.update { p -> p.copy(reader = p.reader.copy(customBackgroundArgb = argb)) } },
                                size = 30.dp,
                                label = Formats.hex(argb),
                            )
                        }
                    }
                }
                SwitchLine(str("Keep screen on while reading"), reader.keepScreenOn) { on -> vm.update { p -> p.copy(reader = p.reader.copy(keepScreenOn = on)) } }
                SwitchLine(str("Lock orientation"), reader.lockOrientation) { on -> vm.update { p -> p.copy(reader = p.reader.copy(lockOrientation = on)) } }
                SwitchLine(str("Tap margins to turn pages"), reader.tapTurnsPage) { on -> vm.update { p -> p.copy(reader = p.reader.copy(tapTurnsPage = on)) } }
            }

            SettingsCard(str("Drawing & tools"), Icons.Outlined.Style) {
                SwitchLine(str("Pressure sensitivity"), reader.pressureSensitivity) { on -> vm.update { p -> p.copy(reader = p.reader.copy(pressureSensitivity = on)) } }
                SwitchLine(str("Palm rejection"), reader.palmRejection) { on -> vm.update { p -> p.copy(reader = p.reader.copy(palmRejection = on)) } }
                SwitchLine(str("Draw with stylus only"), reader.stylusOnlyDrawing) { on -> vm.update { p -> p.copy(reader = p.reader.copy(stylusOnlyDrawing = on)) } }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        str("Quick tools in the reader dock"),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        str("%1\$d of %2\$d pinned", pinnedTools.size, ToolDockConfig.MAX_QUICK_TOOLS),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    str("Pin the brushes and shapes you reach for most. Empty means only the All tools button is shown."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ToolDockConfig.allowedTools.forEach { tool ->
                        val selected = tool.name in pinnedNames
                        PulpChip(
                            text = toolName(tool),
                            selected = selected,
                            enabled = selected || pinnedTools.size < ToolDockConfig.MAX_QUICK_TOOLS,
                            onClick = {
                                val next = ToolDockConfig.toggle(reader.quickTools, tool)
                                vm.update { p -> p.copy(reader = p.reader.copy(quickTools = next)) }
                            },
                        )
                    }
                }
                TextButton(onClick = {
                    vm.update { p -> p.copy(reader = p.reader.copy(quickTools = ToolDockConfig.reset())) }
                }) { Text(str("Reset quick tools")) }
            }

            SettingsCard(str("Study"), Icons.Outlined.AutoStories) {
                SettingLabel(str("Daily study goal"))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    STUDY_GOALS.forEach { minutes ->
                        PulpChip(
                            text = str("%1\$d min", minutes),
                            selected = prefs.dailyGoalMinutes == minutes,
                            onClick = { vm.update { it.copy(dailyGoalMinutes = minutes) } },
                        )
                    }
                }
                Text(
                    str("A gentle target for reading and studying today, tracked only on this device."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsCard(str("Language"), Icons.Outlined.Language) {
                ChipRow {
                    val languages = listOf("system" to str("System"), "en" to "English", "fa" to "فارسی")
                    languages.forEach { (tag, label) ->
                        PulpChip(label, prefs.languageTag == tag, {
                            vm.updateThen({ it.copy(languageTag = tag) }, onCommitted = { onLanguageChange(tag) })
                        })
                    }
                }
                Text(str("Persian uses a full right-to-left layout."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            SettingsCard(str("Backup & Restore"), Icons.Outlined.Backup) {
                Text(
                    str("Local snapshots and backup packages never leave your device unless you save them elsewhere yourself. Android cloud backup is disabled."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onOpenBackup) { Text(str("Backup & Restore")) }
            }

            SettingsCard(str("Privacy"), Icons.Outlined.PrivacyTip) {
                Text("Pulp ${PulpGraph.get(context).appVersion} · Pumpkin Labs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    str("Pulp is free, open source (Apache-2.0), ad-free, account-free and fully offline. There are no analytics, trackers, telemetry or cloud services. Documents are processed only on this device."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("github.com/khiyarusa/pulp-pdf", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun SettingsCard(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(34.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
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
private fun SwitchLine(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
