package com.localslm.data

/**
 * Predefined models with direct download links and metadata.
 * These models are optimized for mobile devices with Q4 quantization.
 */
object PredefinedModels {
    
    val RECOMMENDED_MODELS = listOf(
        PredefinedModel(
            id = "qwen3-4b-thinking",
            name = "Qwen3-4B-Thinking",
            description = "Best all-around logic & math",
            modelSize = "4B",
            ramUsedQ4 = "~2.8 GB",
            primaryStrength = "Best all-around logic & math",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf",
            quantization = "Q4_K_M",
            estimatedSizeMB = 2100
        ),
        PredefinedModel(
            id = "phi-4-mini",
            name = "Phi-4-Mini",
            description = "Scientific accuracy & coding",
            modelSize = "3.8B",
            ramUsedQ4 = "~2.5 GB",
            primaryStrength = "Scientific accuracy & coding",
            downloadUrl = "https://huggingface.co/bartowski/Phi-3.5-mini-instruct-GGUF/resolve/main/Phi-3.5-mini-instruct-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            estimatedSizeMB = 2300
        ),
        PredefinedModel(
            id = "deepseek-r1-1.5b",
            name = "DeepSeek-R1-1.5B",
            description = "Deep reasoning & logic puzzles",
            modelSize = "1.5B",
            ramUsedQ4 = "~1.2 GB",
            primaryStrength = "Deep \"Reasoning\" / Logic puzzles",
            downloadUrl = "https://huggingface.co/bartowski/DeepSeek-R1-Distill-Qwen-1.5B-GGUF/resolve/main/DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            estimatedSizeMB = 1000
        ),
        PredefinedModel(
            id = "llama-3.2-3b",
            name = "Llama 3.2-3B",
            description = "Natural, chatty personality",
            modelSize = "3B",
            ramUsedQ4 = "~2.1 GB",
            primaryStrength = "Natural, chatty personality",
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            estimatedSizeMB = 1900
        )
    )
    
    /**
     * Get a predefined model by ID.
     */
    fun getModelById(id: String): PredefinedModel? {
        return RECOMMENDED_MODELS.find { it.id == id }
    }
    
    /**
     * Get the filename for a predefined model.
     */
    fun getFilenameForModel(model: PredefinedModel): String {
        return model.downloadUrl.substringAfterLast("/")
    }
}

/**
 * Data class representing a predefined model with download information.
 */
data class PredefinedModel(
    val id: String,
    val name: String,
    val description: String,
    val modelSize: String,
    val ramUsedQ4: String,
    val primaryStrength: String,
    val downloadUrl: String,
    val quantization: String,
    val estimatedSizeMB: Long
)
