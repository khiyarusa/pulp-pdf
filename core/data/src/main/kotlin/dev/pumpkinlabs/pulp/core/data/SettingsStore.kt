package dev.pumpkinlabs.pulp.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.Locale

/** UI language. Persian is the default on Persian devices and the first-class design target. */
enum class AppLanguage(val tag: String) {
    FA("fa"),
    EN("en");

    companion object {
        fun fromTag(tag: String?): AppLanguage = when (tag?.lowercase(Locale.ROOT)) {
            "en" -> EN
            "fa" -> FA
            else -> if (Locale.getDefault().language == "fa") FA else EN
        }
    }
}

/** Reading background theme. */
enum class ReaderThemeName(val key: String) {
    PAPER("PAPER"),
    SEPIA("SEPIA"),
    NIGHT("NIGHT"),
    AMOLED("AMOLED");

    companion object {
        fun fromKey(key: String?): ReaderThemeName = entries.firstOrNull { it.key == key } ?: PAPER
    }
}

/** Comfort filter applied to rendered PDF pages. */
enum class PageFilterName(val key: String) {
    NORMAL("NONE"),
    NIGHT_SOFT("NIGHT"),
    INVERT("INVERT"),
    GRAYSCALE("GRAYSCALE"),
    SEPIA("SEPIA");

    companion object {
        fun fromKey(key: String?): PageFilterName = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

/** All user preferences owned by the new shell. */
data class AppSettings(
    val language: AppLanguage = AppLanguage.fromTag(null),
    val dark: Boolean = false,
    val readerTheme: ReaderThemeName = ReaderThemeName.PAPER,
    val pageFilter: PageFilterName = PageFilterName.NORMAL,
    val pagedMode: Boolean = true,
)

private val Context.pulpSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "pulp_settings")

/**
 * Preferences persisted in the same DataStore file as 0.6 (`pulp_settings`) so the first launch
 * after upgrading can carry over language, appearance, reader theme and page filter from the
 * legacy JSON blob (`app_preferences_json_v1`) without losing them.
 */
class SettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val legacyKey = stringPreferencesKey("app_preferences_json_v1")
    private val languageKey = stringPreferencesKey("v2_language")
    private val darkKey = booleanPreferencesKey("v2_dark")
    private val readerThemeKey = stringPreferencesKey("v2_reader_theme")
    private val pageFilterKey = stringPreferencesKey("v2_page_filter")
    private val pagedModeKey = booleanPreferencesKey("v2_paged_mode")
    private val migratedKey = booleanPreferencesKey("v2_migrated_from_06")

    val settings: Flow<AppSettings> = appContext.pulpSettingsDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> read(prefs) }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setLanguage(language: AppLanguage) = update { it[languageKey] = language.tag }
    suspend fun setDark(dark: Boolean) = update { it[darkKey] = dark }
    suspend fun setReaderTheme(theme: ReaderThemeName) = update { it[readerThemeKey] = theme.key }
    suspend fun setPageFilter(filter: PageFilterName) = update { it[pageFilterKey] = filter.key }
    suspend fun setPagedMode(paged: Boolean) = update { it[pagedModeKey] = paged }

    private suspend fun update(transform: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        appContext.pulpSettingsDataStore.edit { prefs ->
            transform(prefs)
            prefs[migratedKey] = true
        }
    }

    private fun read(prefs: Preferences): AppSettings {
        val legacy = prefs[legacyKey]
        val language = prefs[languageKey]?.let { AppLanguage.fromTag(it) }
            ?: AppLanguage.fromTag(legacyField(legacy, "languageTag")?.takeIf { it != "system" })
        val dark = prefs[darkKey] ?: (legacyField(legacy, "themeMode") == "dark")
        val theme = prefs[readerThemeKey] ?: legacyField(legacy, "readingTheme")?.let { old ->
            when (old) {
                "SEPIA" -> ReaderThemeName.SEPIA.key
                "NIGHT" -> ReaderThemeName.NIGHT.key
                "BLACK" -> ReaderThemeName.AMOLED.key
                else -> ReaderThemeName.PAPER.key
            }
        } ?: ReaderThemeName.PAPER.key
        val filter = prefs[pageFilterKey] ?: legacyField(legacy, "pageFilter") ?: PageFilterName.NORMAL.key
        return AppSettings(
            language = language,
            dark = dark,
            readerTheme = ReaderThemeName.fromKey(theme),
            pageFilter = PageFilterName.fromKey(filter),
            pagedMode = prefs[pagedModeKey] ?: true,
        )
    }

    private fun legacyField(json: String?, name: String): String? {
        if (json.isNullOrBlank()) return null
        return Regex("\"$name\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.getOrNull(1)
    }
}
