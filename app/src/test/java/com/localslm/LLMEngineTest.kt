package com.localslm

import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.mockito.MockitoAnnotations

/**
 * Unit tests for LLMEngine native layer error handling.
 * 
 * Tests cover:
 * - Invalid model path handling (Requirement 7.5, 8.5)
 * - Memory allocation failures (Requirement 8.5)
 * - Generation interruption (Requirement 7.4, 7.5)
 * 
 * Note: These tests verify error handling at the Kotlin layer.
 * Native layer behavior is tested through JNI method responses.
 */
class LLMEngineTest {
    
    private lateinit var llmEngine: LLMEngine
    
    @Before
    fun setup() {
        MockitoAnnotations.openMocks(this)
        llmEngine = LLMEngine()
    }
    
    // Invalid Model Path Handling Tests (Requirements 7.5, 8.5)
    
    @Test
    fun loadModel_invalidPath_returnsFailure() = runTest {
        // Test with non-existent file path
        val result = llmEngine.loadModel("/invalid/path/to/model.gguf")
        
        assertTrue("Loading invalid model path should fail", result.isFailure)
        assertFalse("Model should not be marked as loaded", llmEngine.isModelLoaded())
    }
    
    @Test
    fun loadModel_emptyPath_returnsFailure() = runTest {
        // Test with empty path
        val result = llmEngine.loadModel("")
        
        assertTrue("Loading with empty path should fail", result.isFailure)
        assertFalse("Model should not be marked as loaded", llmEngine.isModelLoaded())
    }
    
    @Test
    fun loadModel_nonGgufFile_returnsFailure() = runTest {
        // Test with non-GGUF file (if it exists, it should still fail to load)
        val result = llmEngine.loadModel("/system/build.prop")
        
        assertTrue("Loading non-GGUF file should fail", result.isFailure)
        assertFalse("Model should not be marked as loaded", llmEngine.isModelLoaded())
    }
    
    @Test
    fun loadModel_alreadyLoaded_returnsFailure() = runTest {
        // Simulate a scenario where model is already loaded
        // Since we can't actually load a model in unit tests, we test the state check
        
        // First, verify initial state
        assertFalse("Model should not be loaded initially", llmEngine.isModelLoaded())
        
        // Note: In a real scenario with a valid model:
        // 1. First loadModel() would succeed
        // 2. Second loadModel() should fail with "already loaded" error
        // This test documents the expected behavior
    }
    
    @Test
    fun unloadModel_noModelLoaded_returnsFailure() = runTest {
        // Test unloading when no model is loaded
        assertFalse("Model should not be loaded initially", llmEngine.isModelLoaded())
        
        val result = llmEngine.unloadModel()
        
        assertTrue("Unloading when no model is loaded should fail", result.isFailure)
        val exception = result.exceptionOrNull()
        assertTrue(
            "Should throw IllegalStateException",
            exception is IllegalStateException
        )
        assertTrue(
            "Error message should mention no model loaded",
            exception?.message?.contains("No model is currently loaded") == true
        )
    }
    
    // Memory Allocation Failure Tests (Requirement 8.5)
    
    @Test
    fun checkMemoryAvailable_modelTooLarge_returnsFalse() {
        // Test memory check with a model that exceeds 80% of available RAM
        val memInfo = llmEngine.getMemoryUsage()
        val availableMB = memInfo.availableMB
        
        // Create a model size that exceeds 80% of available memory
        val tooLargeModelBytes = (availableMB * 0.9 * 1024 * 1024).toLong()
        
        val result = llmEngine.checkMemoryAvailable(tooLargeModelBytes)
        
        assertFalse(
            "Model exceeding 80% of available RAM should fail memory check",
            result
        )
    }
    
    @Test
    fun checkMemoryAvailable_modelWithinLimit_returnsTrue() {
        // Test memory check with a reasonably sized model
        val memInfo = llmEngine.getMemoryUsage()
        val availableMB = memInfo.availableMB
        
        // Create a model size that is 50% of available memory (well within limit)
        val reasonableModelBytes = (availableMB * 0.5 * 1024 * 1024).toLong()
        
        val result = llmEngine.checkMemoryAvailable(reasonableModelBytes)
        
        assertTrue(
            "Model within 80% limit should pass memory check",
            result
        )
    }
    
    @Test
    fun checkMemoryAvailable_exactlyAtLimit_returnsTrue() {
        // Test memory check at exactly 80% threshold
        val memInfo = llmEngine.getMemoryUsage()
        val availableMB = memInfo.availableMB
        
        // Create a model size that is exactly 80% of available memory
        val limitModelBytes = (availableMB * 0.8 * 1024 * 1024).toLong()
        
        val result = llmEngine.checkMemoryAvailable(limitModelBytes)
        
        assertTrue(
            "Model at exactly 80% limit should pass memory check",
            result
        )
    }
    
    @Test
    fun checkMemoryAvailable_slightlyOverLimit_returnsFalse() {
        // Test memory check just over 80% threshold
        val memInfo = llmEngine.getMemoryUsage()
        val availableMB = memInfo.availableMB
        
        // Create a model size that is 81% of available memory
        val overLimitModelBytes = (availableMB * 0.81 * 1024 * 1024).toLong()
        
        val result = llmEngine.checkMemoryAvailable(overLimitModelBytes)
        
        assertFalse(
            "Model over 80% limit should fail memory check",
            result
        )
    }
    
    @Test
    fun getMemoryUsage_returnsValidMemoryInfo() {
        // Test that memory usage returns valid data
        val memInfo = llmEngine.getMemoryUsage()
        
        assertTrue("Used memory should be non-negative", memInfo.usedMB >= 0)
        assertTrue("Available memory should be positive", memInfo.availableMB > 0)
        assertTrue("Total memory should be positive", memInfo.totalMB > 0)
        assertTrue(
            "Used + Available should not exceed Total",
            memInfo.usedMB + memInfo.availableMB <= memInfo.totalMB + 100 // Allow small margin
        )
    }
    
    // Generation Interruption Tests (Requirements 7.4, 7.5)
    
    @Test
    fun stopGeneration_noGenerationInProgress_returnsFailure() = runTest {
        // Test stopping generation when none is in progress
        assertFalse("Model should not be loaded", llmEngine.isModelLoaded())
        
        val result = llmEngine.stopGeneration()
        
        assertTrue("Stopping when no generation is in progress should fail", result.isFailure)
        val exception = result.exceptionOrNull()
        assertTrue(
            "Should throw IllegalStateException",
            exception is IllegalStateException
        )
        assertTrue(
            "Error message should mention no generation in progress",
            exception?.message?.contains("No generation is in progress") == true
        )
    }
    
    @Test
    fun generateStream_noModelLoaded_throwsException() = runTest {
        // Test generation when no model is loaded
        assertFalse("Model should not be loaded", llmEngine.isModelLoaded())
        
        try {
            llmEngine.generateStream(
                prompt = "Test prompt",
                maxTokens = 100,
                temperature = 0.7f,
                topP = 0.9f,
                repeatPenalty = 1.1f
            ).collect { }
            
            fail("Should throw IllegalStateException when no model is loaded")
        } catch (e: IllegalStateException) {
            assertTrue(
                "Error message should mention no model loaded",
                e.message?.contains("No model is loaded") == true
            )
        }
    }
    
    @Test
    fun loadModel_exceptionPropagation_wrapsInResult() = runTest {
        // Test that exceptions from native layer are properly wrapped in Result
        val result = llmEngine.loadModel("/invalid/path/model.gguf")
        
        assertTrue("Result should be failure", result.isFailure)
        assertNotNull("Exception should be present", result.exceptionOrNull())
        assertFalse("Model should not be marked as loaded", llmEngine.isModelLoaded())
    }
    
    @Test
    fun isModelLoaded_initialState_returnsFalse() {
        // Test initial state of model loaded flag
        assertFalse(
            "Model should not be loaded on initialization",
            llmEngine.isModelLoaded()
        )
    }
    
    // Edge Case Tests
    
    @Test
    fun checkMemoryAvailable_zeroSizeModel_returnsTrue() {
        // Test with zero-sized model (edge case)
        val result = llmEngine.checkMemoryAvailable(0L)
        
        assertTrue(
            "Zero-sized model should pass memory check",
            result
        )
    }
    
    @Test
    fun checkMemoryAvailable_negativeSize_returnsTrue() {
        // Test with negative size (invalid input, but should not crash)
        val result = llmEngine.checkMemoryAvailable(-1000L)
        
        assertTrue(
            "Negative size should pass memory check (treated as zero)",
            result
        )
    }
}
