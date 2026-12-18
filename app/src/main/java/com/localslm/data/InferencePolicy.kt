package com.localslm.data

import java.security.MessageDigest

data class TokenBudget(val promptTokens: Int, val outputTokens: Int)

object InferencePolicy {
    const val MAX_INPUT_BYTES = 128 * 1024
    fun budget(settings: AppSettings): TokenBudget {
        val valid = SettingsPolicy.normalize(settings)
        return TokenBudget(valid.memoryWindowSize, valid.maxTokens)
    }
}

/** Small, memory-only cache. Only complete greedy responses are eligible; never stores prompt text. */
class ResponseCache(private val maxEntries: Int = 16, private val maxBytes: Int = 256 * 1024) {
    private val entries = LinkedHashMap<String, String>(16, 0.75f, true)
    private var bytes = 0
    fun clear() { entries.clear(); bytes = 0 }
    fun get(key: String): String? = entries[key]
    fun put(key: String, response: String) {
        val size = response.toByteArray(Charsets.UTF_8).size
        if (size > maxBytes) return
        entries.remove(key)?.let { bytes -= it.toByteArray(Charsets.UTF_8).size }
        entries[key] = response
        bytes += size
        while (entries.size > maxEntries || bytes > maxBytes) {
            val oldest = entries.entries.iterator()
            val entry = oldest.next()
            bytes -= entry.value.toByteArray(Charsets.UTF_8).size
            oldest.remove()
        }
    }
    companion object {
        fun key(scope: String, model: String, prompt: String, settings: AppSettings, outputTokens: Int): String {
            val digest = MessageDigest.getInstance("SHA-256")
            // Length-prefix fields so adversarial delimiters cannot create equivalent keys.
            listOf(scope, model, prompt, outputTokens.toString(), settings.temperature.toString(),
                settings.topP.toString(), settings.repeatPenalty.toString(), settings.stopRepetition.toString(),
                settings.inferenceTimeoutSeconds.toString()).forEach { field ->
                val value = field.toByteArray(Charsets.UTF_8)
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(value.size).array())
                digest.update(value)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
