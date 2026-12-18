package com.localslm.data

/**
 * Predefined models with direct download links and metadata.
 * These models are optimized for mobile devices with Q4 quantization.
 */
object PredefinedModels {
    
    val RECOMMENDED_MODELS = listOf(
        PredefinedModel(
            id = "qwen2.5-0.5b-instruct",
            name = "Qwen2.5-0.5B-Instruct",
            description = "Smallest download and lowest memory requirement",
            modelSize = "0.5B",
            ramUsedQ4 = "See device estimate",
            primaryStrength = "Lightweight everyday chat; start here on lower-memory phones",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            sha256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db",
            sizeBytes = 491400032,
            kvBytesPerToken = 12288,
            quantization = "Q4_K_M",
            estimatedSizeMB = 491
        ),
        PredefinedModel(
            id = "qwen2.5-3b-instruct",
            name = "Qwen2.5-3B-Instruct",
            description = "Best all-around logic & math",
            modelSize = "3B",
            ramUsedQ4 = "~2.8 GB",
            primaryStrength = "Best all-around logic & math",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/7dabda4d13d513e3e842b20f0d435c732f172cbe/qwen2.5-3b-instruct-q4_k_m.gguf",
            sha256 = "626b4a6678b86442240e33df819e00132d3ba7dddfe1cdc4fbb18e0a9615c62d",
            sizeBytes = 2104932768,
            kvBytesPerToken = 36864,
            quantization = "Q4_K_M",
            estimatedSizeMB = 2100
        ),
        PredefinedModel(
            id = "phi-3.5-mini",
            name = "Phi-3.5-Mini",
            description = "Scientific accuracy & coding",
            modelSize = "3.8B",
            ramUsedQ4 = "~2.5 GB",
            primaryStrength = "Scientific accuracy & coding",
            downloadUrl = "https://huggingface.co/bartowski/Phi-3.5-mini-instruct-GGUF/resolve/6d70da17e749a471ccb62ade694486011a75cda3/Phi-3.5-mini-instruct-Q4_K_M.gguf",
            sha256 = "e4165e3a71af97f1b4820da61079826d8752a2088e313af0c7d346796c38eff5",
            sizeBytes = 2393232672,
            kvBytesPerToken = 393216,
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
            downloadUrl = "https://huggingface.co/bartowski/DeepSeek-R1-Distill-Qwen-1.5B-GGUF/resolve/9cc28b17e86fa2415fcb070f8ee5ec27c965aa61/DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf",
            sha256 = "1741e5b2d062b07acf048bf0d2c514dadf2a48f94e2b4aa0cfe069af3838ee2f",
            sizeBytes = 1117320800,
            kvBytesPerToken = 28672,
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
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/5ab33fa94d1d04e903623ae72c95d1696f09f9e8/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            sha256 = "6c1a2b41161032677be168d354123594c0e6e67d2b9227c84f296ad037c728ff",
            sizeBytes = 2019377696,
            kvBytesPerToken = 114688,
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
    val estimatedSizeMB: Long,
    val sha256: String,
    val sizeBytes: Long,
    val kvBytesPerToken: Long = 0
)
