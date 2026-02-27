package com.localslm.data

import android.content.Context
import androidx.work.WorkManager
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.mockito.Mock
import org.mockito.Mockito.*
import org.mockito.MockitoAnnotations
import java.io.File

/**
 * Unit tests for ModelManager class.
 * 
 * Tests cover:
 * - URL validation for .gguf extension
 * - Model listing from directory
 * - Model deletion
 * - Metadata extraction from filenames
 */
class ModelManagerTest {
    
    @Mock
    private lateinit var context: Context
    
    @Mock
    private lateinit var workManager: WorkManager
    
    @Mock
    private lateinit var fileManager: FileManager
    
    private lateinit var modelManager: ModelManager
    
    @Before
    fun setup() {
        MockitoAnnotations.openMocks(this)
        modelManager = ModelManager(context, workManager, fileManager)
    }
    
    // URL Validation Tests (Requirement 2.1)
    
    @Test
    fun validateModelUrl_validHttpsGgufUrl_returnsValid() {
        val url = "https://huggingface.co/models/model-Q4_K_M.gguf"
        val result = modelManager.validateModelUrl(url)
        assertTrue(result is ValidationResult.Valid)
    }
    
    @Test
    fun validateModelUrl_validHttpGgufUrl_returnsValid() {
        val url = "http://example.com/model.gguf"
        val result = modelManager.validateModelUrl(url)
        assertTrue(result is ValidationResult.Valid)
    }
    
    @Test
    fun validateModelUrl_uppercaseGgufExtension_returnsValid() {
        val url = "https://example.com/model.GGUF"
        val result = modelManager.validateModelUrl(url)
        assertTrue(result is ValidationResult.Valid)
    }
    
    @Test
    fun validateModelUrl_emptyUrl_returnsInvalid() {
        val result = modelManager.validateModelUrl("")
        assertTrue(result is ValidationResult.Invalid)
        assertEquals("URL cannot be empty", (result as ValidationResult.Invalid).reason)
    }
    
    @Test
    fun validateModelUrl_blankUrl_returnsInvalid() {
        val result = modelManager.validateModelUrl("   ")
        assertTrue(result is ValidationResult.Invalid)
        assertEquals("URL cannot be empty", (result as ValidationResult.Invalid).reason)
    }
    
    @Test
    fun validateModelUrl_noProtocol_returnsInvalid() {
        val result = modelManager.validateModelUrl("example.com/model.gguf")
        assertTrue(result is ValidationResult.Invalid)
        assertEquals("URL must start with http:// or https://", (result as ValidationResult.Invalid).reason)
    }
    
    @Test
    fun validateModelUrl_wrongExtension_returnsInvalid() {
        val result = modelManager.validateModelUrl("https://example.com/model.bin")
        assertTrue(result is ValidationResult.Invalid)
        assertEquals("URL must point to a .gguf file", (result as ValidationResult.Invalid).reason)
    }
    
    @Test
    fun validateModelUrl_noExtension_returnsInvalid() {
        val result = modelManager.validateModelUrl("https://example.com/model")
        assertTrue(result is ValidationResult.Invalid)
        assertEquals("URL must point to a .gguf file", (result as ValidationResult.Invalid).reason)
    }
    
    // Metadata Extraction Tests (Requirement 2.7)
    
    @Test
    fun getModelMetadata_extractsQ4KMQuantization() = runTest {
        val tempDir = File.createTempFile("test", "")
        tempDir.delete()
        tempDir.mkdir()
        
        val tempFile = File(tempDir, "model-Q4_K_M.gguf")
        tempFile.writeText("test content")
        
        val metadata = modelManager.getModelMetadata(tempFile.absolutePath)
        
        assertEquals("Q4_K_M", metadata.quantization)
        assertTrue(metadata.sizeBytes > 0)
        tempFile.delete()
        tempDir.delete()
    }
    
    @Test
    fun getModelMetadata_extractsQ5KSQuantization() = runTest {
        val tempDir = File.createTempFile("test", "")
        tempDir.delete()
        tempDir.mkdir()
        
        val tempFile = File(tempDir, "model-Q5_K_S.gguf")
        tempFile.writeText("test content")
        
        val metadata = modelManager.getModelMetadata(tempFile.absolutePath)
        
        assertEquals("Q5_K_S", metadata.quantization)
        tempFile.delete()
        tempDir.delete()
    }
    
    @Test
    fun getModelMetadata_extractsQ8Quantization() = runTest {
        val tempDir = File.createTempFile("test", "")
        tempDir.delete()
        tempDir.mkdir()
        
        val tempFile = File(tempDir, "model-Q8_0.gguf")
        tempFile.writeText("test content")
        
        val metadata = modelManager.getModelMetadata(tempFile.absolutePath)
        
        assertEquals("Q8_0", metadata.quantization)
        tempFile.delete()
        tempDir.delete()
    }
    
    @Test
    fun getModelMetadata_lowercaseQuantization_normalizesToUppercase() = runTest {
        val tempDir = File.createTempFile("test", "")
        tempDir.delete()
        tempDir.mkdir()
        
        val tempFile = File(tempDir, "model-q4_k_m.gguf")
        tempFile.writeText("test content")
        
        val metadata = modelManager.getModelMetadata(tempFile.absolutePath)
        
        assertEquals("Q4_K_M", metadata.quantization)
        tempFile.delete()
        tempDir.delete()
    }
    
    @Test
    fun getModelMetadata_noQuantizationInFilename_returnsUnknown() = runTest {
        val tempDir = File.createTempFile("test", "")
        tempDir.delete()
        tempDir.mkdir()
        
        val tempFile = File(tempDir, "model.gguf")
        tempFile.writeText("test content")
        
        val metadata = modelManager.getModelMetadata(tempFile.absolutePath)
        
        assertEquals("Unknown", metadata.quantization)
        tempFile.delete()
        tempDir.delete()
    }
    
    @Test
    fun getModelMetadata_quantizationWithDot_extracts() = runTest {
        val tempDir = File.createTempFile("test", "")
        tempDir.delete()
        tempDir.mkdir()
        
        val tempFile = File(tempDir, "model.Q4_K_M.gguf")
        tempFile.writeText("test content")
        
        val metadata = modelManager.getModelMetadata(tempFile.absolutePath)
        
        assertEquals("Q4_K_M", metadata.quantization)
        tempFile.delete()
        tempDir.delete()
    }
    
    @Test
    fun getModelMetadata_quantizationWithUnderscore_extracts() = runTest {
        val tempDir = File.createTempFile("test", "")
        tempDir.delete()
        tempDir.mkdir()
        
        val tempFile = File(tempDir, "model_Q4_K_M.gguf")
        tempFile.writeText("test content")
        
        val metadata = modelManager.getModelMetadata(tempFile.absolutePath)
        
        assertEquals("Q4_K_M", metadata.quantization)
        tempFile.delete()
        tempDir.delete()
    }
    
    // Model Listing Tests (Requirement 2.6)
    
    @Test
    fun getDownloadedModels_withMockedFileManager_returnsModelInfo() = runTest {
        val modelDir = File.createTempFile("models", "")
        modelDir.delete()
        modelDir.mkdir()
        
        val testFile = File(modelDir, "test-model-Q4_K_M.gguf")
        testFile.writeText("test content")
        
        `when`(fileManager.getModelStoragePath()).thenReturn(modelDir)
        
        val models = modelManager.getDownloadedModels()
        val testModel = models.find { it.name == "test-model-Q4_K_M.gguf" }
        
        assertNotNull(testModel)
        assertEquals("test-model-Q4_K_M", testModel?.id)
        assertEquals("Q4_K_M", testModel?.quantization)
        assertTrue(testModel?.sizeBytes ?: 0 > 0)
        
        testFile.delete()
        modelDir.delete()
    }
    
    // Model Deletion Tests (Requirement 3.10)
    
    @Test
    fun deleteModel_existingModel_deletesSuccessfully() = runTest {
        val modelDir = File.createTempFile("models", "")
        modelDir.delete()
        modelDir.mkdir()
        
        val testFile = File(modelDir, "delete-test.gguf")
        testFile.writeText("test content")
        
        `when`(fileManager.getModelStoragePath()).thenReturn(modelDir)
        `when`(fileManager.deleteFile(testFile.absolutePath)).thenReturn(true)
        
        assertTrue(testFile.exists())
        
        val result = modelManager.deleteModel("delete-test")
        
        assertTrue(result.isSuccess)
        
        modelDir.deleteRecursively()
    }
    
    @Test
    fun deleteModel_nonExistentModel_returnsFailure() = runTest {
        val modelDir = File.createTempFile("models", "")
        modelDir.delete()
        modelDir.mkdir()
        
        `when`(fileManager.getModelStoragePath()).thenReturn(modelDir)
        
        val result = modelManager.deleteModel("non-existent-model")
        
        assertTrue(result.isFailure)
        val exception = result.exceptionOrNull()
        assertTrue(exception is IllegalArgumentException)
        assertTrue(exception?.message?.contains("Model not found") == true)
        
        modelDir.delete()
    }
}
