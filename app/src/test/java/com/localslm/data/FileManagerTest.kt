package com.localslm.data

import android.content.Context
import android.os.Environment
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.*
import org.mockito.junit.MockitoJUnitRunner
import java.io.File
import java.io.RandomAccessFile
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Unit tests for FileManager class.
 * Tests file management utilities, validation, and disk space checking.
 */
@RunWith(MockitoJUnitRunner::class)
class FileManagerTest {
    
    @Mock
    private lateinit var mockContext: Context
    
    private lateinit var fileManager: FileManager
    private lateinit var tempDir: File
    
    @Before
    fun setup() {
        // Create temporary directory for testing
        tempDir = createTempDir("filemanager_test")
        
        // Mock context to return our temp directory
        `when`(mockContext.getExternalFilesDir(null)).thenReturn(tempDir)
        
        fileManager = FileManager(mockContext)
    }
    
    @Test
    fun `getModelStoragePath creates models directory if not exists`() {
        val modelPath = fileManager.getModelStoragePath()
        
        assertNotNull(modelPath)
        assertTrue(modelPath.exists())
        assertTrue(modelPath.isDirectory)
        assertEquals("models", modelPath.name)
    }
    
    @Test
    fun `getModelStoragePath returns existing models directory`() {
        // Create models directory first
        val modelsDir = File(tempDir, "models")
        modelsDir.mkdirs()
        
        val modelPath = fileManager.getModelStoragePath()
        
        assertEquals(modelsDir.absolutePath, modelPath.absolutePath)
        assertTrue(modelPath.exists())
    }
    
    @Test
    fun `validateModelFile returns Invalid when file does not exist`() {
        val result = fileManager.validateModelFile("/nonexistent/model.gguf")
        
        assertTrue(result is FileValidationResult.Invalid)
        assertEquals("File does not exist", (result as FileValidationResult.Invalid).reason)
    }
    
    @Test
    fun `validateModelFile returns Invalid when file is too small`() {
        // Create a very small file
        val smallFile = File(tempDir, "small.gguf")
        smallFile.writeBytes(byteArrayOf(1, 2, 3))
        
        val result = fileManager.validateModelFile(smallFile.absolutePath)
        
        assertTrue(result is FileValidationResult.Invalid)
        assertTrue((result as FileValidationResult.Invalid).reason.contains("too small"))
    }
    
    @Test
    fun `validateModelFile returns Invalid when GGUF magic number is wrong`() {
        // Create file with wrong magic number
        val invalidFile = File(tempDir, "invalid.gguf")
        RandomAccessFile(invalidFile, "rw").use { raf ->
            // Write wrong magic number in little-endian
            raf.write(0x12)
            raf.write(0x34)
            raf.write(0x56)
            raf.write(0x78)
            // Pad to minimum size
            raf.write(ByteArray(1024))
        }
        
        val result = fileManager.validateModelFile(invalidFile.absolutePath)
        
        assertTrue(result is FileValidationResult.Invalid)
        assertTrue((result as FileValidationResult.Invalid).reason.contains("magic number mismatch"))
    }
    
    @Test
    fun `validateModelFile returns Valid for correct GGUF file`() {
        // Create file with correct GGUF magic number (little-endian)
        // GGUF = 0x46554747, in little-endian bytes: 0x47, 0x47, 0x55, 0x46
        val validFile = File(tempDir, "valid.gguf")
        RandomAccessFile(validFile, "rw").use { raf ->
            raf.write(0x47)
            raf.write(0x47)
            raf.write(0x55)
            raf.write(0x46)
            raf.write(byteArrayOf(3, 0, 0, 0))
            raf.write(byteArrayOf(1, 0, 0, 0, 0, 0, 0, 0))
            raf.write(byteArrayOf(1, 0, 0, 0, 0, 0, 0, 0))
            // Pad to minimum size
            raf.write(ByteArray(1024))
        }
        
        val result = fileManager.validateModelFile(validFile.absolutePath)
        
        assertTrue(result is FileValidationResult.Valid)
    }
    
    @Test
    fun `getFileSize returns correct size for existing file`() {
        val testFile = File(tempDir, "test.txt")
        val testData = "Hello, World!".toByteArray()
        testFile.writeBytes(testData)
        
        val size = fileManager.getFileSize(testFile.absolutePath)
        
        assertNotNull(size)
        assertEquals(testData.size.toLong(), size)
    }
    
    @Test
    fun `getFileSize returns null for non-existent file`() {
        val size = fileManager.getFileSize("/nonexistent/file.txt")
        
        assertEquals(null, size)
    }
    
    @Test
    fun `deleteFile returns true when file is deleted successfully`() {
        val testFile = File(tempDir, "delete_me.txt")
        testFile.writeText("test content")
        assertTrue(testFile.exists())
        
        val result = fileManager.deleteFile(testFile.absolutePath)
        
        assertTrue(result)
        assertFalse(testFile.exists())
    }
    
    @Test
    fun `deleteFile returns false when file does not exist`() {
        val result = fileManager.deleteFile("/nonexistent/file.txt")
        
        assertFalse(result)
    }
    
    @Test
    fun `DiskSpaceInfo calculates MB values correctly`() {
        val diskSpace = DiskSpaceInfo(
            availableBytes = 1024L * 1024 * 100, // 100 MB
            totalBytes = 1024L * 1024 * 1000,    // 1000 MB
            usedBytes = 1024L * 1024 * 900       // 900 MB
        )
        
        assertEquals(100L, diskSpace.availableMB)
        assertEquals(1000L, diskSpace.totalMB)
        assertEquals(900L, diskSpace.usedMB)
        assertEquals(90, diskSpace.usagePercentage)
    }
}
