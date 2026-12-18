package com.localslm.data

object PromptTemplate {
    /** Display-only estimate. Native inference uses the loaded model's tokenizer and chat template. */
    fun estimateTokenCount(text: String): Int = (text.length / 4).coerceAtLeast(1)
}
