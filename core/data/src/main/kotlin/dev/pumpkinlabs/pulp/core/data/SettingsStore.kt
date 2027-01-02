package dev.pumpkinlabs.pulp.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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

/** Body typeface for reflowable documents (EPUB, FB2, TXT, Markdown, ...). */
enum class ReflowFontName(val key: String) {
    SERIF("SERIF"),
    SANS("SANS"),
    MONO("MONO");

    companion object {
        fun fromKey(key: String?): ReflowFontName = entries.firstOrNull { it.key == key } ?: SERIF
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
    val reflowFontScale: Float = 1f,
    val reflowFont: ReflowFontName = ReflowFontName.SERIF,
    val comicRtl: Boolean = false,
    val backupFrequency: String = "off",
    val backupFolderUri: String = "",
    val backupEncrypt: Boolean = false,
    val backupIncludeDocuments: Boolean = false,
    val backupRetention: Int = 5,
    val lastBackupAt: Long = 0L,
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
    private val reflowFontScaleKey = floatPreferencesKey("v2_reflow_font_scale")
    private val reflowFontKey = stringPreferencesKey("v2_reflow_font")
    private val comicRtlKey = booleanPreferencesKey("v2_comic_rtl")
    private val backupFrequencyKey = stringPreferencesKey("v2_backup_frequency")
    private val backupFolderUriKey = stringPreferencesKey("v2_backup_folder")
    private val backupEncryptKey = booleanPreferencesKey("v2_backup_encrypt")
    private val backupIncludeDocumentsKey = booleanPreferencesKey("v2_backup_include_documents")
    private val backupRetentionKey = intPreferencesKey("v2_backup_retention")
    private val lastBackupAtKey = longPreferencesKey("v2_backup_last_at")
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
    suspend fun setReflowFontScale(scale: Float) = update { it[reflowFontScaleKey] = scale.coerceIn(0.75f, 2f) }
    suspend fun setReflowFont(font: ReflowFontName) = update { it[reflowFontKey] = font.key }
    suspend fun setComicRtl(rtl: Boolean) = update { it[comicRtlKey] = rtl }
    suspend fun setBackupFrequency(frequency: String) = update { it[backupFrequencyKey] = frequency }
    suspend fun setBackupFolderUri(uri: String) = update { it[backupFolderUriKey] = uri }
    suspend fun setBackupEncrypt(encrypt: Boolean) = update { it[backupEncryptKey] = encrypt }
    suspend fun setBackupIncludeDocuments(include: Boolean) = update { it[backupIncludeDocumentsKey] = include }
    suspend fun setBackupRetention(days: Int) = update { it[backupRetentionKey] = days.coerceIn(1, 20) }
    suspend fun setLastBackupAt(epochMs: Long) = update { it[lastBackupAtKey] = epochMs }

    private suspend fun update(transform: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        val updated = appContext.pulpSettingsDataStore.edit { prefs ->
            transform(prefs)
            prefs[migratedKey] = true
        }
        writeMirror(read(updated))
    }

    /**
     * Synchronous snapshot of the last written settings (a tiny SharedPreferences mirror), used as
     * the first-frame value so the shell paints the right language/theme without waiting for
     * DataStore's first read or recomposing afterwards.
     */
    fun snapshot(): AppSettings {
        val prefs = appContext.getSharedPreferences(MIRROR_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(MIRROR_READY, false)) return AppSettings()
        return AppSettings(
            language = AppLanguage.fromTag(prefs.getString(languageKey.name, null)),
            dark = prefs.getBoolean(darkKey.name, false),
            readerTheme = ReaderThemeName.fromKey(prefs.getString(readerThemeKey.name, null)),
            pageFilter = PageFilterName.fromKey(prefs.getString(pageFilterKey.name, null)),
            pagedMode = prefs.getBoolean(pagedModeKey.name, true),
            reflowFontScale = prefs.getFloat(reflowFontScaleKey.name, 1f),
            reflowFont = ReflowFontName.fromKey(prefs.getString(reflowFontKey.name, null)),
            comicRtl = prefs.getBoolean(comicRtlKey.name, false),
        )
    }

    private fun writeMirror(settings: AppSettings) {
        appContext.getSharedPreferences(MIRROR_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(MIRROR_READY, true)
            .putString(languageKey.name, settings.language.tag)
            .putBoolean(darkKey.name, settings.dark)
            .putString(readerThemeKey.name, settings.readerTheme.key)
            .putString(pageFilterKey.name, settings.pageFilter.key)
            .putBoolean(pagedModeKey.name, settings.pagedMode)
            .putFloat(reflowFontScaleKey.name, settings.reflowFontScale)
            .putString(reflowFontKey.name, settings.reflowFont.key)
            .putBoolean(comicRtlKey.name, settings.comicRtl)
            .apply()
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
            reflowFontScale = (prefs[reflowFontScaleKey] ?: 1f).coerceIn(0.75f, 2f),
            reflowFont = ReflowFontName.fromKey(prefs[reflowFontKey]),
            comicRtl = prefs[comicRtlKey] ?: false,
            backupFrequency = prefs[backupFrequencyKey] ?: "off",
            backupFolderUri = prefs[backupFolderUriKey] ?: "",
            backupEncrypt = prefs[backupEncryptKey] ?: false,
            backupIncludeDocuments = prefs[backupIncludeDocumentsKey] ?: false,
            backupRetention = (prefs[backupRetentionKey] ?: 5).coerceIn(1, 20),
            lastBackupAt = prefs[lastBackupAtKey] ?: 0L,
        )
    }

    private companion object {
        const val MIRROR_NAME = "pulp_settings_mirror"
        const val MIRROR_READY = "mirrored"
    }

    private fun legacyField(json: String?, name: String): String? {
        if (json.isNullOrBlank()) return null
        return Regex("\"$name\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.getOrNull(1)
    }
}
