package com.localslm.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsDataStore(private val context: Context) {

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            AppSettings(
                maxTokens = prefs[PreferencesKeys.MAX_TOKENS] ?: 512,
                temperature = prefs[PreferencesKeys.TEMPERATURE] ?: 0.7f,
                topP = prefs[PreferencesKeys.TOP_P] ?: 0.9f,
                repeatPenalty = prefs[PreferencesKeys.REPEAT_PENALTY] ?: 1.1f,
                contextLength = prefs[PreferencesKeys.CONTEXT_LENGTH] ?: 2048,
                systemInstruction = prefs[PreferencesKeys.SYSTEM_INSTRUCTION] ?: "",
                memoryWindowSize = prefs[PreferencesKeys.MEMORY_WINDOW_SIZE] ?: 2048,
                streamingEnabled = prefs[PreferencesKeys.STREAMING_ENABLED] ?: true,
                memoryEnabled = prefs[PreferencesKeys.MEMORY_ENABLED] ?: true,
                selectedModelId = prefs[PreferencesKeys.SELECTED_MODEL_ID] ?: ""
            )
        }

    suspend fun updateMaxTokens(value: Int) {
        val clamped = value.coerceIn(1, 4096)
        context.dataStore.edit { it[PreferencesKeys.MAX_TOKENS] = clamped }
    }

    suspend fun updateTemperature(value: Float) {
        val clamped = value.coerceIn(0.0f, 2.0f)
        context.dataStore.edit { it[PreferencesKeys.TEMPERATURE] = clamped }
    }

    suspend fun updateTopP(value: Float) {
        val clamped = value.coerceIn(0.0f, 1.0f)
        context.dataStore.edit { it[PreferencesKeys.TOP_P] = clamped }
    }

    suspend fun updateRepeatPenalty(value: Float) {
        val clamped = value.coerceIn(1.0f, 2.0f)
        context.dataStore.edit { it[PreferencesKeys.REPEAT_PENALTY] = clamped }
    }

    suspend fun updateContextLength(value: Int) {
        val clamped = value.coerceIn(512, 8192)
        context.dataStore.edit { it[PreferencesKeys.CONTEXT_LENGTH] = clamped }
    }

    suspend fun updateSystemInstruction(value: String) {
        val trimmed = value.take(2000)
        context.dataStore.edit { it[PreferencesKeys.SYSTEM_INSTRUCTION] = trimmed }
    }

    suspend fun updateMemoryWindowSize(value: Int) {
        val clamped = value.coerceIn(512, 8192)
        context.dataStore.edit { it[PreferencesKeys.MEMORY_WINDOW_SIZE] = clamped }
    }

    suspend fun updateStreamingEnabled(value: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.STREAMING_ENABLED] = value }
    }

    suspend fun updateMemoryEnabled(value: Boolean) {
        context.dataStore.edit { it[PreferencesKeys.MEMORY_ENABLED] = value }
    }

    suspend fun updateSelectedModelId(value: String) {
        context.dataStore.edit { it[PreferencesKeys.SELECTED_MODEL_ID] = value }
    }
}
