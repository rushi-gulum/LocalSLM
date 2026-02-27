package com.localslm.data

object PromptTemplate {

    enum class ModelFamily { LLAMA, CHATML, PHI, GENERIC }

    fun detectFamily(modelName: String): ModelFamily {
        val lower = modelName.lowercase()
        return when {
            lower.contains("llama") -> ModelFamily.LLAMA
            lower.contains("qwen") || lower.contains("deepseek") -> ModelFamily.CHATML
            lower.contains("phi") -> ModelFamily.PHI
            else -> ModelFamily.GENERIC
        }
    }

    fun formatPrompt(
        messages: List<ChatMessage>,
        systemInstruction: String,
        modelFamily: ModelFamily
    ): String = when (modelFamily) {
        ModelFamily.LLAMA -> formatLlama(messages, systemInstruction)
        ModelFamily.CHATML -> formatChatML(messages, systemInstruction)
        ModelFamily.PHI -> formatPhi(messages, systemInstruction)
        ModelFamily.GENERIC -> formatGeneric(messages, systemInstruction)
    }

    private fun formatLlama(messages: List<ChatMessage>, system: String): String {
        // BOS (<|begin_of_text|>) is added by the tokenizer with add_special=true
        val sb = StringBuilder()
        if (system.isNotBlank()) {
            sb.append("<|start_header_id|>system<|end_header_id|>\n\n")
            sb.append(system).append("<|eot_id|>")
        }
        for (msg in messages) {
            val role = if (msg.role == "USER") "user" else "assistant"
            sb.append("<|start_header_id|>$role<|end_header_id|>\n\n")
            sb.append(msg.content).append("<|eot_id|>")
        }
        sb.append("<|start_header_id|>assistant<|end_header_id|>\n\n")
        return sb.toString()
    }

    private fun formatChatML(messages: List<ChatMessage>, system: String): String {
        val sb = StringBuilder()
        if (system.isNotBlank()) {
            sb.append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
        }
        for (msg in messages) {
            val role = if (msg.role == "USER") "user" else "assistant"
            sb.append("<|im_start|>$role\n").append(msg.content).append("<|im_end|>\n")
        }
        sb.append("<|im_start|>assistant\n")
        return sb.toString()
    }

    private fun formatPhi(messages: List<ChatMessage>, system: String): String {
        val sb = StringBuilder()
        if (system.isNotBlank()) {
            sb.append("<|system|>\n").append(system).append("<|end|>\n")
        }
        for (msg in messages) {
            val tag = if (msg.role == "USER") "user" else "assistant"
            sb.append("<|$tag|>\n").append(msg.content).append("<|end|>\n")
        }
        sb.append("<|assistant|>\n")
        return sb.toString()
    }

    private fun formatGeneric(messages: List<ChatMessage>, system: String): String {
        val sb = StringBuilder()
        if (system.isNotBlank()) {
            sb.append("### System:\n").append(system).append("\n\n")
        }
        for (msg in messages) {
            val role = if (msg.role == "USER") "User" else "Assistant"
            sb.append("### $role:\n").append(msg.content).append("\n\n")
        }
        sb.append("### Assistant:\n")
        return sb.toString()
    }

    fun estimateTokenCount(text: String): Int = (text.length / 4).coerceAtLeast(1)

    fun trimToContextWindow(
        messages: List<ChatMessage>,
        maxContextTokens: Int,
        systemInstruction: String
    ): List<ChatMessage> {
        if (messages.isEmpty()) return emptyList()

        val systemTokens = estimateTokenCount(systemInstruction)
        var budget = maxContextTokens - systemTokens - 100 // overhead

        // Always include at least the last message so the user's question is never lost
        if (budget <= 0) {
            return listOf(messages.last())
        }

        val result = mutableListOf<ChatMessage>()
        for (msg in messages.reversed()) {
            val tokens = estimateTokenCount(msg.content)
            if (budget - tokens < 0 && result.isNotEmpty()) break
            budget -= tokens
            result.add(0, msg)
        }
        return result
    }
}
