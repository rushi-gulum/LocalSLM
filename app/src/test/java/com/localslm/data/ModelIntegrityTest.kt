package com.localslm.data

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.net.URL

class ModelIntegrityTest {
    private fun fixture(): File = File.createTempFile("gguf-integrity", ".gguf").apply {
        writeBytes(ByteBuffer.allocate(2048).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46554747).putInt(3).putLong(10).putLong(5).array())
    }
    @Test fun checksumDetectsChangesBeyondHeader() {
        val file = fixture()
        try {
            val hash = ModelIntegrity.sha256(file)
            assertTrue(ModelIntegrity.validate(file, hash) is FileValidationResult.Valid)
            val changed = file.readBytes(); changed[1024] = 42; file.writeBytes(changed)
            assertTrue(ModelIntegrity.validate(file, hash) is FileValidationResult.Invalid)
        } finally { file.delete() }
    }
    @Test fun rejectsMalformedHeaderAndUnsupportedVersions() {
        val file = fixture()
        try {
            val bytes = file.readBytes(); bytes[4] = 99; file.writeBytes(bytes)
            assertTrue(ModelIntegrity.validate(file) is FileValidationResult.Invalid)
            bytes[4] = 3; for (i in 8..15) bytes[i] = 0; file.writeBytes(bytes)
            assertTrue(ModelIntegrity.validate(file) is FileValidationResult.Invalid)
        } finally { file.delete() }
    }
    @Test fun rejectsTraversalEncodedPathsCredentialsAndNonHttpsUrls() {
        for (url in listOf("http://example.org/a.gguf", "https://user:pass@example.org/a.gguf",
            "https://example.org/%2e%2e%2fescape.gguf", "https://example.org/a.gguf#fragment")) {
            assertThrows(IllegalArgumentException::class.java) { ModelIntegrity.filename(url) }
        }
        assertFalse(ModelIntegrity.safeFilename("../escape.gguf"))
        assertFalse(ModelIntegrity.safeFilename("C:\\escape.gguf"))
        assertEquals("a.gguf", ModelIntegrity.filename("https://example.org/a.gguf?download=true"))
    }
    @Test fun resumeRequiresMatchingRangeAndHttpsRedirects() {
        assertEquals(200L, DownloadPolicy.rangeTotal("bytes 100-199/200", 100))
        for (range in listOf("bytes 0-199/200", "bytes 100-200/200", "bytes 100-99/200", "bytes 100-199/*")) {
            assertThrows(IllegalArgumentException::class.java) { DownloadPolicy.rangeTotal(range, 100) }
        }
        assertThrows(IllegalArgumentException::class.java) { DownloadPolicy.requireHttps(URL("http://example.org/model.gguf")) }
        assertThrows(IllegalArgumentException::class.java) { DownloadPolicy.requireHttps(URL("https://user:pass@example.org/model.gguf")) }
    }
    @Test fun catalogPinsEveryArtifactAndNamesMatchItsUrl() {
        for (model in PredefinedModels.RECOMMENDED_MODELS) {
            assertTrue(ModelIntegrity.validHash(model.sha256))
            assertTrue(model.downloadUrl.contains(Regex("/resolve/[a-f0-9]{40}/")))
            assertTrue(model.sizeBytes > 1024)
        }
        assertEquals("Qwen2.5-3B-Instruct", PredefinedModels.getModelById("qwen2.5-3b-instruct")!!.name)
        assertEquals("Phi-3.5-Mini", PredefinedModels.getModelById("phi-3.5-mini")!!.name)
    }
}
