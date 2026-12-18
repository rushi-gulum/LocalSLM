package com.localslm.data

import java.util.Locale

data class DeviceProfile(
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val availableStorageBytes: Long,
    val is64BitProcess: Boolean,
    val abis: List<String>
)

data class ModelFit(
    val estimatedWorkingSetBytes: Long,
    val minimumAvailableRamBytes: Long,
    val requiredStorageBytes: Long,
    val addressSpaceFits: Boolean,
    val ramFits: Boolean,
    val storageFits: Boolean
) {
    val canRun: Boolean get() = addressSpaceFits && ramFits
    val canDownload: Boolean get() = addressSpaceFits && storageFits
}

object DeviceCompatibility {
    private const val MIB = 1024L * 1024
    fun assess(profile: DeviceProfile, weightsBytes: Long, contextLength: Int,
               kvBytesPerToken: Long = 0): ModelFit {
        require(weightsBytes in 1..ModelIntegrity.MAX_MODEL_BYTES) { "Invalid model size" }
        val context = contextLength.coerceIn(512, 8192)
        // FP16 K+V cache dimensions are known for catalog models. Custom models use a conservative estimate.
        val cachePerToken = if (kvBytesPerToken in 1..(16 * MIB)) kvBytesPerToken else 128 * 1024L
        val runtime = if (weightsBytes < 768 * MIB) 256 * MIB else 512 * MIB
        val workingSet = weightsBytes + runtime + cachePerToken * context
        val minimumFree = (workingSet * 5 + 3) / 4 // Keep 20% of available RAM outside the estimate.
        return ModelFit(workingSet, minimumFree, weightsBytes + weightsBytes / 10 + 16 * MIB,
            profile.is64BitProcess || workingSet <= 1536 * MIB,
            profile.availableRamBytes >= minimumFree, profile.availableStorageBytes >= weightsBytes + weightsBytes / 10 + 16 * MIB)
    }
    fun size(bytes: Long): String = String.format(Locale.US, "%.2f GiB", bytes / (1024.0 * 1024 * 1024))
    fun loadProblem(fit: ModelFit, availableRamBytes: Long): String? = when {
        !fit.addressSpaceFits -> "This model is too large for a 32-bit process. Choose the 0.5B model or use a 64-bit Android device."
        !fit.ramFits -> "Estimated free RAM needed: ${size(fit.minimumAvailableRamBytes)}; available: ${size(availableRamBytes)}. Close other apps, reduce context length, or choose a smaller model."
        else -> null
    }
}
