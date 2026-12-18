package com.localslm.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsDataStore(private val context: Context) {
    private fun read(p: Preferences): AppSettings = SettingsPolicy.normalize(AppSettings(
        maxTokens = p[PreferencesKeys.MAX_TOKENS] ?: 128,
        temperature = p[PreferencesKeys.TEMPERATURE] ?: 0.7f,
        topP = p[PreferencesKeys.TOP_P] ?: 0.9f,
        repeatPenalty = p[PreferencesKeys.REPEAT_PENALTY] ?: 1.1f,
        contextLength = p[PreferencesKeys.CONTEXT_LENGTH] ?: 2048,
        systemInstruction = p[PreferencesKeys.SYSTEM_INSTRUCTION] ?: "",
        memoryWindowSize = p[PreferencesKeys.MEMORY_WINDOW_SIZE] ?: 2048,
        streamingEnabled = p[PreferencesKeys.STREAMING_ENABLED] ?: true,
        memoryEnabled = p[PreferencesKeys.MEMORY_ENABLED] ?: true,
        selectedModelId = p[PreferencesKeys.SELECTED_MODEL_ID] ?: "",
        rulesEnabled = p[PreferencesKeys.RULES_ENABLED] ?: true,
        responseCacheEnabled = p[PreferencesKeys.RESPONSE_CACHE_ENABLED] ?: true,
        kvCacheEnabled = p[PreferencesKeys.KV_CACHE_ENABLED] ?: true,
        stopRepetition = p[PreferencesKeys.STOP_REPETITION] ?: true,
        inferenceTimeoutSeconds = p[PreferencesKeys.INFERENCE_TIMEOUT] ?: 60
    ))

    val settings: Flow<AppSettings> = context.dataStore.data.catch {
        if (it is IOException) emit(emptyPreferences()) else throw it
    }.map(::read)

    /** Persist related limits atomically so every observed snapshot is valid for inference. */
    private suspend fun update(change: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val s = SettingsPolicy.normalize(change(read(p)))
            p[PreferencesKeys.MAX_TOKENS] = s.maxTokens
            p[PreferencesKeys.TEMPERATURE] = s.temperature
            p[PreferencesKeys.TOP_P] = s.topP
            p[PreferencesKeys.REPEAT_PENALTY] = s.repeatPenalty
            p[PreferencesKeys.CONTEXT_LENGTH] = s.contextLength
            p[PreferencesKeys.SYSTEM_INSTRUCTION] = s.systemInstruction
            p[PreferencesKeys.MEMORY_WINDOW_SIZE] = s.memoryWindowSize
            p[PreferencesKeys.STREAMING_ENABLED] = s.streamingEnabled
            p[PreferencesKeys.MEMORY_ENABLED] = s.memoryEnabled
            p[PreferencesKeys.SELECTED_MODEL_ID] = s.selectedModelId
            p[PreferencesKeys.RULES_ENABLED] = s.rulesEnabled
            p[PreferencesKeys.RESPONSE_CACHE_ENABLED] = s.responseCacheEnabled
            p[PreferencesKeys.KV_CACHE_ENABLED] = s.kvCacheEnabled
            p[PreferencesKeys.STOP_REPETITION] = s.stopRepetition
            p[PreferencesKeys.INFERENCE_TIMEOUT] = s.inferenceTimeoutSeconds
        }
    }
    suspend fun updateMaxTokens(value: Int) = update { it.copy(maxTokens = value) }
    suspend fun updateTemperature(value: Float) = update { it.copy(temperature = value) }
    suspend fun updateTopP(value: Float) = update { it.copy(topP = value) }
    suspend fun updateRepeatPenalty(value: Float) = update { it.copy(repeatPenalty = value) }
    suspend fun updateContextLength(value: Int) = update { it.copy(contextLength = value) }
    suspend fun updateSystemInstruction(value: String) = update { it.copy(systemInstruction = value) }
    suspend fun updateMemoryWindowSize(value: Int) = update { it.copy(memoryWindowSize = value) }
    suspend fun updateStreamingEnabled(value: Boolean) = update { it.copy(streamingEnabled = value) }
    suspend fun updateMemoryEnabled(value: Boolean) = update { it.copy(memoryEnabled = value) }
    suspend fun updateSelectedModelId(value: String) = update { it.copy(selectedModelId = value) }
    suspend fun updateRulesEnabled(value: Boolean) = update { it.copy(rulesEnabled = value) }
    suspend fun updateResponseCacheEnabled(value: Boolean) = update { it.copy(responseCacheEnabled = value) }
    suspend fun updateKvCacheEnabled(value: Boolean) = update { it.copy(kvCacheEnabled = value) }
    suspend fun updateStopRepetition(value: Boolean) = update { it.copy(stopRepetition = value) }
    suspend fun updateInferenceTimeout(value: Int) = update { it.copy(inferenceTimeoutSeconds = value) }
}
