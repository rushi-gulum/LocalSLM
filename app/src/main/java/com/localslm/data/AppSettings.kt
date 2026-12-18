package com.localslm.data

/**
 * Data class representing application settings for inference and behavior configuration.
 * All settings are persisted using DataStore and restored on app restart.
 */
data class AppSettings(
    val maxTokens: Int = 128,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val repeatPenalty: Float = 1.1f,
    val contextLength: Int = 2048,
    val systemInstruction: String = "",
    val memoryWindowSize: Int = 2048,
    val streamingEnabled: Boolean = true,
    val memoryEnabled: Boolean = true,
    val selectedModelId: String = "",
    val rulesEnabled: Boolean = true,
    val responseCacheEnabled: Boolean = true,
    val kvCacheEnabled: Boolean = true,
    val stopRepetition: Boolean = true,
    val inferenceTimeoutSeconds: Int = 60
)
