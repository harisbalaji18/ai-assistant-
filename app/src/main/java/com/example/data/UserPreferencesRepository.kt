package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AssistantMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.voxaDataStore: DataStore<Preferences> by preferencesDataStore(name = "voxa_prefs")

data class UserPreferences(
    val autoSpeakReplies: Boolean = false,
    val speechRate: Float = 1.0f,
    val selectedModeId: String = AssistantMode.PERSONAL.id
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak_replies")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SELECTED_MODE = stringPreferencesKey("selected_mode_id")
    }

    val preferencesFlow: Flow<UserPreferences> = context.voxaDataStore.data.map { prefs ->
        UserPreferences(
            autoSpeakReplies = prefs[Keys.AUTO_SPEAK] ?: false,
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.0f,
            selectedModeId = prefs[Keys.SELECTED_MODE] ?: AssistantMode.PERSONAL.id
        )
    }

    suspend fun setAutoSpeak(enabled: Boolean) {
        context.voxaDataStore.edit { prefs ->
            prefs[Keys.AUTO_SPEAK] = enabled
        }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.voxaDataStore.edit { prefs ->
            prefs[Keys.SPEECH_RATE] = rate.coerceIn(0.75f, 1.5f)
        }
    }

    suspend fun setSelectedMode(modeId: String) {
        context.voxaDataStore.edit { prefs ->
            prefs[Keys.SELECTED_MODE] = modeId
        }
    }
}
