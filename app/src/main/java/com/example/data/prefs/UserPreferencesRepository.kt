package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.SearchMode
import com.example.data.model.ThemePreference
import com.example.data.model.UiLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.userSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "uyghur_lexicon_prefs")

data class UserSettings(
    val uiLanguage: UiLanguage = UiLanguage.PERSIAN,
    val turkishFirst: Boolean = false,
    val defaultSearchMode: SearchMode = SearchMode.RELAXED,
    val textScale: Float = 1.0f,
    val themePreference: ThemePreference = ThemePreference.SYSTEM
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val UI_LANGUAGE = stringPreferencesKey("ui_language")
        val TURKISH_FIRST = booleanPreferencesKey("turkish_first")
        val SEARCH_MODE = stringPreferencesKey("search_mode")
        val TEXT_SCALE = floatPreferencesKey("text_scale")
        val THEME = stringPreferencesKey("theme_preference")
    }

    val settingsFlow: Flow<UserSettings> = context.userSettingsDataStore.data.map { prefs ->
        val lang = when (prefs[Keys.UI_LANGUAGE]) {
            UiLanguage.TURKISH.key -> UiLanguage.TURKISH
            else -> UiLanguage.PERSIAN
        }
        val mode = when (prefs[Keys.SEARCH_MODE]) {
            SearchMode.STRICT.key -> SearchMode.STRICT
            else -> SearchMode.RELAXED
        }
        val theme = when (prefs[Keys.THEME]) {
            ThemePreference.LIGHT.key -> ThemePreference.LIGHT
            ThemePreference.DARK.key -> ThemePreference.DARK
            else -> ThemePreference.SYSTEM
        }
        UserSettings(
            uiLanguage = lang,
            turkishFirst = prefs[Keys.TURKISH_FIRST] ?: false,
            defaultSearchMode = mode,
            textScale = (prefs[Keys.TEXT_SCALE] ?: 1.0f).coerceIn(0.85f, 1.45f),
            themePreference = theme
        )
    }

    suspend fun setUiLanguage(language: UiLanguage) {
        context.userSettingsDataStore.edit { it[Keys.UI_LANGUAGE] = language.key }
    }

    suspend fun setTurkishFirst(turkishFirst: Boolean) {
        context.userSettingsDataStore.edit { it[Keys.TURKISH_FIRST] = turkishFirst }
    }

    suspend fun setSearchMode(mode: SearchMode) {
        context.userSettingsDataStore.edit { it[Keys.SEARCH_MODE] = mode.key }
    }

    suspend fun setTextScale(scale: Float) {
        context.userSettingsDataStore.edit { it[Keys.TEXT_SCALE] = scale.coerceIn(0.85f, 1.45f) }
    }

    suspend fun setThemePreference(pref: ThemePreference) {
        context.userSettingsDataStore.edit { it[Keys.THEME] = pref.key }
    }
}
