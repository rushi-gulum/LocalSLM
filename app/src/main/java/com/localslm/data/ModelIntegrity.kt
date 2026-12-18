package com.localslm.data

import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import java.security.MessageDigest

object ModelIntegrity {
    const val MAX_MODEL_BYTES = 8L * 1024 * 1024 * 1024
    fun validHash(hash: String) = hash.matches(Regex("[a-fA-F0-9]{64}"))
    fun safeFilename(name: String): Boolean = name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,179}\\.[gG][gG][uU][fF]")) && !name.contains("..")
    fun filename(url: String): String {
        val uri = URI(url)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.fragment == null) {
            "A valid HTTPS URL without credentials or fragment is required"
        }
        require(uri.path.split('/').none { it == "." || it == ".." } &&
            !Regex("%2f|%5c", RegexOption.IGNORE_CASE).containsMatchIn(uri.rawPath)) { "Encoded separators and traversal are not allowed" }
        val name = uri.path.substringAfterLast('/')
        require(safeFilename(name)) { "URL must end with a safe .gguf filename" }
        return name
    }
    fun file(directory: File, name: String): File {
        require(safeFilename(name)) { "Invalid model filename" }
        val result = File(directory, name).canonicalFile
        require(result.parentFile == directory.canonicalFile) { "Model path escapes its directory" }
        return result
    }
    fun sha256(file: File, checkCancelled: () -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                checkCancelled()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    fun validate(file: File, expectedSha256: String? = null, checkCancelled: () -> Unit = {}): FileValidationResult {
        if (!file.isFile) return FileValidationResult.Invalid("File does not exist")
        if (!file.canRead()) return FileValidationResult.Invalid("File is not readable")
        if (file.length() < 1024) return FileValidationResult.Invalid("File is too small to be a valid GGUF model")
        if (file.length() > MAX_MODEL_BYTES) return FileValidationResult.Invalid("Model exceeds the 8 GiB limit")
        return try {
            RandomAccessFile(file, "r").use { input ->
                fun littleInt() = Integer.reverseBytes(input.readInt())
                fun littleLong() = java.lang.Long.reverseBytes(input.readLong())
                if (littleInt() != 0x46554747) return FileValidationResult.Invalid("Invalid GGUF format: magic number mismatch")
                if (littleInt() !in 2..3) return FileValidationResult.Invalid("Unsupported GGUF version")
                val tensors = littleLong()
                val metadata = littleLong()
                if (tensors !in 1..1000000L || metadata !in 1..1000000L)
                    return FileValidationResult.Invalid("Invalid GGUF header counts")
            }
            if (expectedSha256 != null && (!validHash(expectedSha256) || !sha256(file, checkCancelled).equals(expectedSha256, true)))
                FileValidationResult.Invalid("SHA-256 mismatch. Obtain the model and checksum from a trusted publisher.")
            else FileValidationResult.Valid
        } catch (e: java.io.IOException) { FileValidationResult.Invalid("Cannot read GGUF file") }
    }
}
