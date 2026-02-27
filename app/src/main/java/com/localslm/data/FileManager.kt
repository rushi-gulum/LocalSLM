package com.localslm.data

import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.io.File
import java.io.RandomAccessFile

/**
 * FileManager handles model storage operations, file validation, and disk space management.
 * 
 * Responsibilities:
 * - Provide paths for model storage and exports
 * - Validate GGUF model files and detect corruption
 * - Check available disk space
 * 
 * Requirements: 2.4, 6.6, 10.2
 */
class FileManager(private val context: Context) {
    
    companion object {
        private const val MODELS_DIR = "models"
        private const val GGUF_MAGIC = 0x46554747 // "GGUF" in little-endian
        private const val MIN_GGUF_SIZE = 1024L // Minimum valid GGUF file size (1KB)
    }
    
    /**
     * Returns the directory path for storing downloaded models.
     * Path: /Android/data/com.localslm/models/
     * 
     * Requirement 2.4: Store model files in app-specific external storage
     */
    fun getModelStoragePath(): File {
        val externalFilesDir = context.getExternalFilesDir(null)
            ?: throw IllegalStateException("External storage not available")
        
        val modelsDir = File(externalFilesDir, MODELS_DIR)
        if (!modelsDir.exists()) {
            modelsDir.mkdirs()
        }
        
        return modelsDir
    }
    
    /**
     * Returns the directory path for exporting conversations.
     * Path: Downloads folder
     * 
     * Requirement 6.6: Save export files to Android Downloads folder
     */
    fun getExportPath(): File {
        val downloadsDir = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS
        )
        
        if (!downloadsDir.exists()) {
            downloadsDir.mkdirs()
        }
        
        return downloadsDir
    }
    
    /**
     * Validates a GGUF model file for corruption.
     * Checks:
     * - File exists and is readable
     * - File size is reasonable (>1KB)
     * - GGUF magic number is present at file start
     * 
     * Requirement 10.2: Detect corrupted GGUF files during load
     * 
     * @param modelPath Path to the GGUF model file
     * @return ValidationResult indicating if file is valid or reason for failure
     */
    fun validateModelFile(modelPath: String): FileValidationResult {
        val file = File(modelPath)
        
        // Check file exists
        if (!file.exists()) {
            return FileValidationResult.Invalid("File does not exist")
        }
        
        // Check file is readable
        if (!file.canRead()) {
            return FileValidationResult.Invalid("File is not readable")
        }
        
        // Check minimum file size
        val fileSize = file.length()
        if (fileSize < MIN_GGUF_SIZE) {
            return FileValidationResult.Invalid("File is too small to be a valid GGUF model")
        }
        
        // Validate GGUF magic number
        return try {
            RandomAccessFile(file, "r").use { raf ->
                // Read first 4 bytes as little-endian integer
                val byte1 = raf.read()
                val byte2 = raf.read()
                val byte3 = raf.read()
                val byte4 = raf.read()
                
                if (byte1 < 0 || byte2 < 0 || byte3 < 0 || byte4 < 0) {
                    return FileValidationResult.Invalid("File is too short to contain GGUF header")
                }
                
                // Construct little-endian integer
                val magic = (byte4 shl 24) or (byte3 shl 16) or (byte2 shl 8) or byte1
                
                if (magic == GGUF_MAGIC) {
                    FileValidationResult.Valid
                } else {
                    FileValidationResult.Invalid(
                        "Invalid GGUF format: magic number mismatch (expected 0x${GGUF_MAGIC.toString(16)}, got 0x${magic.toString(16)})"
                    )
                }
            }
        } catch (e: Exception) {
            FileValidationResult.Invalid("Error reading file: ${e.message}")
        }
    }
    
    /**
     * Checks available disk space on the device.
     * 
     * Requirement 2.4, 10.2: Ensure sufficient space for model downloads
     * 
     * @return DiskSpaceInfo containing available and total space in bytes
     */
    fun checkDiskSpace(): DiskSpaceInfo {
        val externalFilesDir = context.getExternalFilesDir(null)
            ?: throw IllegalStateException("External storage not available")
        
        val stat = StatFs(externalFilesDir.path)
        val availableBytes = stat.availableBlocksLong * stat.blockSizeLong
        val totalBytes = stat.blockCountLong * stat.blockSizeLong
        val usedBytes = totalBytes - availableBytes
        
        return DiskSpaceInfo(
            availableBytes = availableBytes,
            totalBytes = totalBytes,
            usedBytes = usedBytes
        )
    }
    
    /**
     * Checks if there is sufficient disk space for a file of given size.
     * 
     * @param requiredBytes Size in bytes needed
     * @param bufferPercentage Additional buffer percentage (default 10%)
     * @return true if sufficient space is available
     */
    fun hasSufficientSpace(requiredBytes: Long, bufferPercentage: Int = 10): Boolean {
        val diskSpace = checkDiskSpace()
        val requiredWithBuffer = requiredBytes * (100 + bufferPercentage) / 100
        return diskSpace.availableBytes >= requiredWithBuffer
    }
    
    /**
     * Gets the size of a file in bytes.
     * 
     * @param filePath Path to the file
     * @return File size in bytes, or null if file doesn't exist
     */
    fun getFileSize(filePath: String): Long? {
        val file = File(filePath)
        return if (file.exists()) file.length() else null
    }
    
    /**
     * Deletes a file from storage.
     * 
     * @param filePath Path to the file to delete
     * @return true if deletion was successful
     */
    fun deleteFile(filePath: String): Boolean {
        val file = File(filePath)
        return if (file.exists()) {
            file.delete()
        } else {
            false
        }
    }
}

/**
 * Result of file validation operation.
 */
sealed class FileValidationResult {
    object Valid : FileValidationResult()
    data class Invalid(val reason: String) : FileValidationResult()
}

/**
 * Information about disk space availability.
 */
data class DiskSpaceInfo(
    val availableBytes: Long,
    val totalBytes: Long,
    val usedBytes: Long
) {
    val availableMB: Long get() = availableBytes / (1024 * 1024)
    val totalMB: Long get() = totalBytes / (1024 * 1024)
    val usedMB: Long get() = usedBytes / (1024 * 1024)
    val usagePercentage: Int get() = ((usedBytes.toDouble() / totalBytes) * 100).toInt()
}
