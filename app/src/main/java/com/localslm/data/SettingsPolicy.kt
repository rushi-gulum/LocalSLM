package com.localslm.data

object SettingsPolicy {
    const val MIN_INPUT_TOKENS = 64
    const val SYSTEM_INSTRUCTION_LIMIT = 2000
    fun outputLimit(context: Int): Int = minOf(4096, context - MIN_INPUT_TOKENS - 1)
    fun inputLimit(context: Int, output: Int): Int = context - output - 1
    fun systemText(value: String): String {
        var end = minOf(value.length, SYSTEM_INSTRUCTION_LIMIT)
        if (end > 0 && end < value.length && Character.isHighSurrogate(value[end - 1])) end--
        return value.substring(0, end)
    }
    fun normalize(value: AppSettings): AppSettings {
        val context = ((value.contextLength.coerceIn(512, 8192) + 256) / 512 * 512).coerceIn(512, 8192)
        val output = value.maxTokens.coerceIn(1, outputLimit(context))
        return value.copy(
            contextLength = context,
            maxTokens = output,
            memoryWindowSize = value.memoryWindowSize.coerceIn(MIN_INPUT_TOKENS, inputLimit(context, output)),
            temperature = if (value.temperature.isFinite()) value.temperature.coerceIn(0f, 2f) else 0.7f,
            topP = if (value.topP.isFinite()) value.topP.coerceIn(0.01f, 1f) else 0.9f,
            repeatPenalty = if (value.repeatPenalty.isFinite()) value.repeatPenalty.coerceIn(1f, 2f) else 1.1f,
            inferenceTimeoutSeconds = value.inferenceTimeoutSeconds.coerceIn(5, 180),
            systemInstruction = systemText(value.systemInstruction)
        )
    }
}
