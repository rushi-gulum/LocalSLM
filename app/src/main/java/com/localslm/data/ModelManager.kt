package com.localslm.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.app.ActivityManager
import android.os.Build
import android.os.Process

/**
 * ModelManager handles model download and storage operations.
 * 
 * Responsibilities:
 * - Validate model URLs for .gguf extension
 * - Manage model downloads via WorkManager
 * - Scan and list downloaded models
 * - Delete models from storage
 * - Extract model metadata from filenames
 * 
 * Requirements: 2.1, 2.6, 2.7, 3.10, 12.2
 */
class ModelManager(
    private val context: Context,
    private val workManager: WorkManager,
    private val fileManager: FileManager
) {
    fun is64BitProcess(): Boolean = Process.is64Bit()
    fun deviceProfile(): DeviceProfile {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        return DeviceProfile(memory.totalMem, memory.availMem, fileManager.checkDiskSpace().availableBytes,
            Process.is64Bit(), Build.SUPPORTED_ABIS.toList())
    }
    suspend fun importModel(uri: Uri, filename: String, sha256: String) = withContext(Dispatchers.IO) {
        val jobContext = currentCoroutineContext()
        val input = context.contentResolver.openInputStream(uri) ?: error("Cannot open the selected model")
        input.use { fileManager.importModel(it, filename, sha256) { jobContext.ensureActive() } }
    }
    
    companion object {
        private const val GGUF_EXTENSION = ".gguf"
        private const val DOWNLOAD_WORK_PREFIX = "model_download_"
    }
    
    /**
     * Validates that a URL points to a GGUF model file.
     * 
     * Requirement 2.1: Validate that URL ends with .gguf extension
     * 
     * @param url The URL to validate
     * @return ValidationResult indicating if URL is valid or reason for failure
     */
    fun validateModelUrl(url: String): ValidationResult {
        if (url.isBlank()) {
            return ValidationResult.Invalid("URL cannot be empty")
        }

        // Enforce HTTPS for security
        if (!url.startsWith("https://")) {
            return ValidationResult.Invalid("URL must use HTTPS for secure downloads")
        }

        try {
            ModelIntegrity.filename(url)
        } catch (e: Exception) {
            return ValidationResult.Invalid("Invalid URL format: ${e.message}")
        }

        return ValidationResult.Valid
    }
    
    /**
     * Initiates a model download using WorkManager.
     * 
     * Requirement 2.2: Initiate background download using WorkManager
     * 
     * @param url The URL of the GGUF model to download
     * @return Result containing the WorkManager UUID on success, or error on failure
     */
    fun downloadModel(url: String, sha256: String = "", expectedSize: Long = 0): Result<UUID> {
        // Validate URL first
        val validationResult = validateModelUrl(url)
        if (validationResult is ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(validationResult.reason))
        }
        
        // Extract model name from URL
        if (!ModelIntegrity.validHash(sha256)) return Result.failure(IllegalArgumentException("A trusted SHA-256 checksum is required"))
        val modelName = ModelIntegrity.filename(url)
        
        // Create work request with input data
        val inputData = Data.Builder()
            .putString("url", url)
            .putString("modelName", modelName)
            .putString("sha256", sha256)
            .putLong("expectedSize", expectedSize)
            .build()
        
        val downloadRequest = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(inputData)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        
        // Enqueue work with unique name to prevent duplicates
        val workName = "$DOWNLOAD_WORK_PREFIX${modelName}"
        workManager.enqueueUniqueWork(
            workName,
            ExistingWorkPolicy.KEEP,
            downloadRequest
        )
        
        return Result.success(downloadRequest.id)
    }
    
    /**
     * Cancels an ongoing model download.
     * 
     * @param workId The UUID of the WorkManager task to cancel
     * @return Result indicating success or failure
     */
    fun cancelDownload(workId: UUID): Result<Unit> {
        return try {
            workManager.cancelWorkById(workId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    /**
     * Observes the progress of a model download.
     * 
     * Requirement 2.3: Display progress indicator showing percentage completion
     * 
     * @param workId The UUID of the WorkManager task to observe
     * @return Flow emitting DownloadProgress updates
     */
    fun observeDownloadProgress(workId: UUID): Flow<DownloadProgress> {
        return workManager.getWorkInfoByIdFlow(workId).map { workInfo ->
            when (workInfo?.state) {
                WorkInfo.State.ENQUEUED -> DownloadProgress(
                    bytesDownloaded = 0,
                    totalBytes = 0,
                    percentage = 0,
                    status = DownloadStatus.PENDING
                )
                WorkInfo.State.RUNNING -> {
                    val progress = workInfo.progress
                    val bytesDownloaded = progress.getLong("bytesDownloaded", 0)
                    val totalBytes = progress.getLong("totalBytes", 0)
                    val percentage = if (totalBytes > 0) {
                        ((bytesDownloaded.toDouble() / totalBytes) * 100).toInt()
                    } else {
                        0
                    }
                    DownloadProgress(
                        bytesDownloaded = bytesDownloaded,
                        totalBytes = totalBytes,
                        percentage = percentage,
                        status = DownloadStatus.RUNNING
                    )
                }
                WorkInfo.State.SUCCEEDED -> DownloadProgress(
                    bytesDownloaded = 0,
                    totalBytes = 0,
                    percentage = 100,
                    status = DownloadStatus.COMPLETED
                )
                WorkInfo.State.FAILED -> DownloadProgress(
                    bytesDownloaded = 0,
                    totalBytes = 0,
                    percentage = 0,
                    status = DownloadStatus.FAILED,
                    errorMessage = workInfo.outputData.getString("error")
                        ?: "Download failed. Please check your connection."
                )
                WorkInfo.State.CANCELLED -> DownloadProgress(
                    bytesDownloaded = 0,
                    totalBytes = 0,
                    percentage = 0,
                    status = DownloadStatus.PAUSED
                )
                else -> DownloadProgress(
                    bytesDownloaded = 0,
                    totalBytes = 0,
                    percentage = 0,
                    status = DownloadStatus.PENDING
                )
            }
        }
    }
    
    /**
     * Scans the model directory and returns a list of downloaded models.
     * 
     * Requirement 2.6: Allow users to select and switch between available models
     * Requirement 2.7: Show model metadata including file size and quantization type
     * 
     * @return List of ModelInfo for all downloaded models
     */
    suspend fun getDownloadedModels(): List<ModelInfo> {
        val modelDir = fileManager.getModelStoragePath()
        val modelFiles = modelDir.listFiles { file ->
            file.isFile && file.name.endsWith(GGUF_EXTENSION, ignoreCase = true)
        } ?: emptyArray()
        
        return modelFiles.map { file ->
            val metadata = getModelMetadata(file.absolutePath)
            ModelInfo(
                id = file.nameWithoutExtension,
                name = file.name,
                path = file.absolutePath,
                sizeBytes = file.length(),
                quantization = metadata.quantization,
                downloadDate = file.lastModified()
            )
        }.sortedByDescending { it.downloadDate }
    }
    
    /**
     * Deletes a model from storage.
     * 
     * Requirement 3.10: Provide functionality to delete individual downloaded models
     * 
     * @param modelId The ID of the model to delete (filename without extension)
     * @return Result indicating success or failure
     */
    suspend fun deleteModel(modelId: String): Result<Unit> {
        val modelDir = fileManager.getModelStoragePath()
        val modelFile = try { ModelIntegrity.file(modelDir, "$modelId$GGUF_EXTENSION") }
            catch (e: IllegalArgumentException) { return Result.failure(e) }
        
        if (!modelFile.exists()) {
            return Result.failure(IllegalArgumentException("Model not found: $modelId"))
        }
        
        return try {
            val deleted = fileManager.deleteFile(modelFile.absolutePath)
            if (deleted) {
                Result.success(Unit)
            } else {
                Result.failure(Exception("Failed to delete model file"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    /**
     * Extracts metadata from a model file.
     * Parses the filename to extract quantization information.
     * 
     * Requirement 2.7: Show model metadata including quantization type
     * 
     * Common GGUF filename patterns:
     * - model-name-Q4_K_M.gguf
     * - model-name-q4_k_m.gguf
     * - model-name.Q4_K_M.gguf
     * - model-name_Q4_K_M.gguf
     * 
     * @param modelPath Path to the model file
     * @return ModelMetadata containing extracted information
     */
    suspend fun getModelMetadata(modelPath: String): ModelMetadata {
        val file = File(modelPath)
        val sizeBytes = file.length()
        
        // Extract quantization from filename
        val filename = file.nameWithoutExtension
        val quantization = extractQuantization(filename)
        
        return ModelMetadata(
            quantization = quantization,
            sizeBytes = sizeBytes,
            architecture = null // Architecture detection would require parsing GGUF header
        )
    }
    
    /**
     * Extracts quantization type from model filename.
     * 
     * Looks for common quantization patterns like Q4_K_M, Q5_K_S, Q8_0, etc.
     * 
     * @param filename The model filename (without extension)
     * @return Quantization string or "Unknown" if not found
     */
    private fun extractQuantization(filename: String): String {
        // Common quantization patterns: Q4_K_M, Q5_K_S, Q8_0, etc.
        val quantizationRegex = Regex(
            "[Qq]\\d+_[KkMmSs]_[MmSsLl]|[Qq]\\d+_[KkMmSs]|[Qq]\\d+_\\d+",
            RegexOption.IGNORE_CASE
        )
        
        val match = quantizationRegex.find(filename)
        return match?.value?.uppercase() ?: "Unknown"
    }
    
    /**
     * Downloads a predefined model by ID.
     * 
     * @param modelId The ID of the predefined model to download
     * @return Result containing the WorkManager UUID on success, or error on failure
     */
    fun downloadPredefinedModel(modelId: String): Result<UUID> {
        val predefinedModel = PredefinedModels.getModelById(modelId)
            ?: return Result.failure(IllegalArgumentException("Unknown model ID: $modelId"))
        
        return downloadModel(predefinedModel.downloadUrl, predefinedModel.sha256, predefinedModel.sizeBytes)
    }
    
    /**
     * Gets the list of recommended predefined models.
     * 
     * @return List of PredefinedModel objects
     */
    fun getRecommendedModels(): List<PredefinedModel> {
        return PredefinedModels.RECOMMENDED_MODELS
    }
    
    /**
     * Returns the path to the model storage directory.
     * 
     * @return File pointing to the model storage directory
     */
    fun getModelStoragePath(): File {
        return fileManager.getModelStoragePath()
    }
}

/**
 * Result of URL validation operation.
 */
sealed class ValidationResult {
    object Valid : ValidationResult()
    data class Invalid(val reason: String) : ValidationResult()
}

/**
 * Information about a downloaded model.
 */
data class ModelInfo(
    val id: String,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val quantization: String,
    val downloadDate: Long
) {
    val sizeMB: Long get() = sizeBytes / (1024 * 1024)
}

/**
 * Progress information for a model download.
 */
data class DownloadProgress(
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val percentage: Int,
    val status: DownloadStatus,
    val errorMessage: String? = null
)

/**
 * Status of a model download operation.
 */
enum class DownloadStatus {
    PENDING, RUNNING, PAUSED, COMPLETED, FAILED
}

/**
 * Metadata extracted from a model file.
 */
data class ModelMetadata(
    val quantization: String,
    val sizeBytes: Long,
    val architecture: String?
) {
    val sizeMB: Long get() = sizeBytes / (1024 * 1024)
}
