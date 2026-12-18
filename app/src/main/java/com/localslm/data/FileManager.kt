package com.localslm.data

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.InputStream

class FileManager(private val context: Context) {
    fun getModelStoragePath(): File {
        val base = context.getExternalFilesDir(null) ?: error("External storage not available")
        return File(base, "models").apply { check(isDirectory || mkdirs()) { "Cannot create model storage" } }
    }
    fun getExportPath(): File = File(context.cacheDir, "exports").apply { mkdirs() }
    fun validateModelFile(modelPath: String): FileValidationResult = ModelIntegrity.validate(File(modelPath))

    private fun receipt(name: String): File {
        require(ModelIntegrity.safeFilename(name))
        val dir = File(context.filesDir, "model-trust").apply { check(isDirectory || mkdirs()) }
        return File(dir, "$name.sha256")
    }
    fun expectedHash(name: String): String? = PredefinedModels.RECOMMENDED_MODELS
        .find { PredefinedModels.getFilenameForModel(it) == name }?.sha256
        ?: receipt(name).takeIf { it.isFile }?.readText()?.trim()?.takeIf(ModelIntegrity::validHash)

    fun validateTrustedModel(path: String, checkCancelled: () -> Unit = {}): FileValidationResult {
        val file = File(path)
        if (!ModelIntegrity.safeFilename(file.name) || file.canonicalFile.parentFile != getModelStoragePath().canonicalFile)
            return FileValidationResult.Invalid("Model is outside app storage")
        val hash = expectedHash(file.name)
            ?: return FileValidationResult.Invalid("No trusted checksum. Import this model with its publisher's SHA-256 first.")
        return ModelIntegrity.validate(file, hash, checkCancelled)
    }

    fun recordVerifiedHash(name: String, hash: String) {
        require(ModelIntegrity.validHash(hash))
        val pinned = PredefinedModels.RECOMMENDED_MODELS.find { PredefinedModels.getFilenameForModel(it) == name }
        require(pinned == null || pinned.sha256.equals(hash, true)) { "Checksum differs from the pinned catalog" }
        val target = receipt(name)
        val temp = File(target.parentFile, target.name + ".tmp")
        temp.writeText(hash.lowercase())
        check(temp.renameTo(target)) { "Cannot save model verification receipt" }
    }

    fun importModel(input: InputStream, name: String, hash: String, checkCancelled: () -> Unit = {}) {
        require(ModelIntegrity.validHash(hash)) { "A trusted SHA-256 checksum is required" }
        val dir = getModelStoragePath()
        val output = ModelIntegrity.file(dir, name)
        require(!output.exists()) { "A model with this name already exists. Delete it before importing." }
        val temp = File.createTempFile("import-", ".tmp", dir)
        try {
            input.use { source -> temp.outputStream().buffered().use { dest ->
                val buffer = ByteArray(256 * 1024)
                var total = 0L
                while (true) {
                    checkCancelled()
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= ModelIntegrity.MAX_MODEL_BYTES) { "Model exceeds the 8 GiB limit" }
                    check(hasSufficientSpace(count.toLong())) { "Insufficient storage" }
                    dest.write(buffer, 0, count)
                }
            } }
            val validation = ModelIntegrity.validate(temp, hash, checkCancelled)
            require(validation is FileValidationResult.Valid) { (validation as FileValidationResult.Invalid).reason }
            recordVerifiedHash(name, hash)
            check(temp.renameTo(output)) { "Cannot finalize imported model" }
        } finally { temp.delete() }
    }

    fun checkDiskSpace(): DiskSpaceInfo {
        val stat = StatFs(getModelStoragePath().path)
        return DiskSpaceInfo(stat.availableBytes, stat.totalBytes, stat.totalBytes - stat.availableBytes)
    }
    fun hasSufficientSpace(requiredBytes: Long, bufferPercentage: Int = 10): Boolean {
        if (requiredBytes < 0 || requiredBytes > ModelIntegrity.MAX_MODEL_BYTES || bufferPercentage !in 0..100) return false
        val required = requiredBytes + requiredBytes * bufferPercentage / 100 + 16 * 1024 * 1024
        return checkDiskSpace().availableBytes >= required
    }
    fun getFileSize(path: String): Long? = File(path).takeIf { it.isFile }?.length()
    fun deleteFile(path: String): Boolean = File(path).delete()
}

sealed class FileValidationResult {
    object Valid : FileValidationResult()
    data class Invalid(val reason: String) : FileValidationResult()
}
data class DiskSpaceInfo(val availableBytes: Long, val totalBytes: Long, val usedBytes: Long) {
    val availableMB: Long get() = availableBytes / (1024 * 1024)
    val totalMB: Long get() = totalBytes / (1024 * 1024)
    val usedMB: Long get() = usedBytes / (1024 * 1024)
    val usagePercentage: Int get() = if (totalBytes > 0) ((usedBytes.toDouble() / totalBytes) * 100).toInt() else 0
}
