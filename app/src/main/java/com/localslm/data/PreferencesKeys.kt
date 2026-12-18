package com.localslm.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * Object containing all DataStore preference keys for application settings.
 * These keys are used to persist and retrieve settings from DataStore.
 */
object PreferencesKeys {
    val MAX_TOKENS = intPreferencesKey("max_tokens")
    val TEMPERATURE = floatPreferencesKey("temperature")
    val TOP_P = floatPreferencesKey("top_p")
    val REPEAT_PENALTY = floatPreferencesKey("repeat_penalty")
    val CONTEXT_LENGTH = intPreferencesKey("context_length")
    val SYSTEM_INSTRUCTION = stringPreferencesKey("system_instruction")
    val MEMORY_WINDOW_SIZE = intPreferencesKey("memory_window_size")
    val STREAMING_ENABLED = booleanPreferencesKey("streaming_enabled")
    val MEMORY_ENABLED = booleanPreferencesKey("memory_enabled")
    val SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
    val RULES_ENABLED = booleanPreferencesKey("rules_enabled")
    val RESPONSE_CACHE_ENABLED = booleanPreferencesKey("response_cache_enabled")
    val KV_CACHE_ENABLED = booleanPreferencesKey("kv_cache_enabled")
    val STOP_REPETITION = booleanPreferencesKey("stop_repetition")
    val INFERENCE_TIMEOUT = intPreferencesKey("inference_timeout_seconds")
}
