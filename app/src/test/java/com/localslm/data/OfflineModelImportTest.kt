package com.localslm.data

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OfflineModelImportTest {
    @Test fun unverifiedFilesAreRejectedAndTamperingInvalidatesAReceipt() {
        val directory = kotlin.io.path.createTempDirectory("model-trust").toFile()
        try {
            val context = mock(Context::class.java)
            `when`(context.getExternalFilesDir(null)).thenReturn(directory)
            `when`(context.filesDir).thenReturn(File(directory, "private").apply { mkdirs() })
            val files = FileManager(context)
            val model = File(files.getModelStoragePath(), "custom.gguf")
            model.writeBytes(ByteBuffer.allocate(2048).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x46554747).putInt(3).putLong(10).putLong(5).array())
            assertTrue(files.validateTrustedModel(model.path) is FileValidationResult.Invalid)
            val hash = ModelIntegrity.sha256(model)
            files.recordVerifiedHash(model.name, hash)
            assertTrue(files.validateTrustedModel(model.path) is FileValidationResult.Valid)
            val bytes = model.readBytes(); bytes[1500] = 42; model.writeBytes(bytes)
            assertTrue(files.validateTrustedModel(model.path) is FileValidationResult.Invalid)
            assertThrows(IllegalArgumentException::class.java) { files.recordVerifiedHash("../outside.gguf", hash) }
        } finally { directory.deleteRecursively() }
    }
    @Test fun hashVerificationCanBeCancelledWithoutTreatingItAsCorruption() {
        val model = File.createTempFile("model-cancel", ".gguf")
        try {
            model.writeBytes(ByteBuffer.allocate(2048).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x46554747).putInt(3).putLong(10).putLong(5).array())
            assertThrows(kotlinx.coroutines.CancellationException::class.java) {
                ModelIntegrity.validate(model, "0".repeat(64)) { throw kotlinx.coroutines.CancellationException() }
            }
        } finally { model.delete() }
    }
}
