package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AssistantLanguage
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "azk_ai_settings")

data class UserSettings(
    val themePreference: ThemePreference = ThemePreference.DARK,
    val preferredLanguage: AssistantLanguage = AssistantLanguage.AUTO,
    val voiceOutputEnabled: Boolean = true,
    val wakeWordModeEnabled: Boolean = false,
    val speechRate: Float = 1.0f
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_preference")
        val LANGUAGE = stringPreferencesKey("preferred_language")
        val VOICE_OUTPUT = booleanPreferencesKey("voice_output_enabled")
        val WAKE_WORD = booleanPreferencesKey("wake_word_mode_enabled")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val theme = ThemePreference.entries.firstOrNull {
            it.name == prefs[Keys.THEME]
        } ?: ThemePreference.DARK
        val language = AssistantLanguage.fromCode(prefs[Keys.LANGUAGE])
        UserSettings(
            themePreference = theme,
            preferredLanguage = language,
            voiceOutputEnabled = prefs[Keys.VOICE_OUTPUT] ?: true,
            wakeWordModeEnabled = prefs[Keys.WAKE_WORD] ?: false,
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.0f
        )
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.dataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setPreferredLanguage(language: AssistantLanguage) {
        context.dataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setVoiceOutputEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VOICE_OUTPUT] = enabled }
    }

    suspend fun setWakeWordModeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WAKE_WORD] = enabled }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.dataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 1.5f) }
    }
}
