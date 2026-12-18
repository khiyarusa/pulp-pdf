package dev.pumpkinlabs.pulp.core.data.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.pumpkinlabs.pulp.core.common.backup.PulpJson
import dev.pumpkinlabs.pulp.core.common.model.AppPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.io.IOException

private val Context.pulpSettingsStore: DataStore<Preferences> by preferencesDataStore(name = "pulp_settings")

class SettingsRepository(private val context: Context) {
    private val key = stringPreferencesKey("app_preferences_json_v1")

    val preferences: Flow<AppPreferences> = context.pulpSettingsStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs -> decode(prefs[key]) }

    suspend fun current(): AppPreferences = preferences.first()

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        context.pulpSettingsStore.edit { prefs ->
            val current = decode(prefs[key])
            val updated = transform(current)
            prefs[key] = PulpJson.encodeToString(updated)
        }
    }

    suspend fun replaceAll(preferences: AppPreferences) {
        context.pulpSettingsStore.edit { prefs ->
            prefs[key] = PulpJson.encodeToString(preferences)
        }
    }

    private fun decode(json: String?): AppPreferences {
        if (json.isNullOrBlank()) return AppPreferences()
        return runCatching { PulpJson.decodeFromString<AppPreferences>(json) }.getOrDefault(AppPreferences())
    }
}
