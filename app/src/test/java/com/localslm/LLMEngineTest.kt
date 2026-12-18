package com.localslm

import com.localslm.data.ChatMessage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class LLMEngineTest {
    private class Backend : EngineBackend {
        var loads = 0; var unloads = 0; var clears = 0; var generations = 0
        var failLoad = false; var failGenerate = false
        val counter = AtomicLong()
        var run: ((Long, (String) -> Unit) -> Unit)? = null
        var scope = ""; var reuse = false; var timeout = 0
        override fun load(path: String, contextLength: Int): Boolean { loads++; return !failLoad }
        override fun unload(): Boolean { unloads++; return true }
        override fun prepare(roles: Array<String>, contents: Array<String>, system: String, budget: Int) = contents.last()
        override fun generate(prompt: String, maxTokens: Int, temperature: Float, topP: Float, penalty: Float,
            scope: String, reuseCache: Boolean, timeoutMs: Int, stopRepetition: Boolean,
            epoch: Long, callback: (String) -> Unit): Boolean {
            generations++; this.scope = scope; reuse = reuseCache; timeout = timeoutMs
            if (failGenerate) error("Backend failed")
            if (run != null) run!!.invoke(epoch, callback)
            else listOf("नमस्ते ", "😀", "\n    code", " Łódź").forEach(callback)
            return true
        }
        override fun epoch() = counter.get()
        override fun stop() { counter.incrementAndGet() }
        override fun clearCache() { clears++ }
        override fun stats() = longArrayOf(20, 3, 4, 0)
        override fun memory() = longArrayOf(1024, 4096, 5120)
    }
    private suspend fun withLoaded(test: suspend (LLMEngine, Backend) -> Unit) {
        val file = File.createTempFile("localslm", ".gguf")
        try {
            val backend = Backend(); val engine = LLMEngine(backend)
            assertTrue(engine.loadModel(file.path).isSuccess)
            test(engine, backend)
        } finally { file.delete() }
    }
    @Test fun invalidPathsNeverReachNativeBackend() = runTest {
        val backend = Backend(); val engine = LLMEngine(backend)
        assertTrue(engine.loadModel("").isFailure)
        assertTrue(engine.loadModel("/missing/model.gguf").isFailure)
        assertEquals(0, backend.loads)
    }
    @Test fun nativeLoadFailureDoesNotMarkModelLoaded() = runTest {
        val file = File.createTempFile("localslm", ".gguf")
        try {
            val backend = Backend().apply { failLoad = true }; val engine = LLMEngine(backend)
            assertTrue(engine.loadModel(file.path).isFailure)
            assertFalse(engine.isModelLoaded())
        } finally { file.delete() }
    }
    @Test fun duplicateLoadPreservesExistingModel() = runTest { withLoaded { engine, backend ->
        assertTrue(engine.loadModel("missing.gguf").isFailure)
        assertTrue(engine.isModelLoaded()); assertEquals(1, backend.loads)
    } }
    @Test fun unloadedGenerationFailsBeforeCallingBackend() = runTest {
        val backend = Backend(); val engine = LLMEngine(backend)
        try { engine.generateStream("hello", 8, 0f, 1f, 1f).toList(); fail("Expected failure") }
        catch (_: IllegalStateException) { }
        assertEquals(0, backend.generations)
    }
    @Test fun streamPreservesUnicodeWhitespaceAndReportsRealStats() = runTest { withLoaded { engine, backend ->
        val output = engine.generateStream("hello", 8, 0f, 1f, 1f, "conversation-A", true, 5000).toList()
        assertEquals("नमस्ते 😀\n    code Łódź", output.filterNot { it.isComplete }.joinToString("") { it.text })
        assertEquals(20, output.last().stats!!.reusedTokens)
        assertEquals("conversation-A", backend.scope); assertTrue(backend.reuse); assertEquals(5000, backend.timeout)
        assertFalse(engine.isGenerating())
    } }
    @Test fun failureResetsGenerationAndAllowsRetry() = runTest { withLoaded { engine, backend ->
        backend.failGenerate = true
        try { engine.generateStream("a", 8, 0f, 1f, 1f).toList(); fail("Expected failure") } catch (_: IllegalStateException) { }
        assertFalse(engine.isGenerating())
        backend.failGenerate = false
        assertTrue(engine.generateStream("a", 8, 0f, 1f, 1f).toList().last().isComplete)
    } }
    @Test fun backpressureDoesNotDropFastTokens() = runTest { withLoaded { engine, backend ->
        backend.run = { _, callback -> repeat(1000) { callback("x") } }
        val output = engine.generateStream("a", 1000, 0f, 1f, 1f).toList()
        assertEquals(1000, output.count { !it.isComplete })
    } }
    @Test fun cancellationStopsProducerAndAllowsAnotherRequest() = runBlocking { withLoaded { engine, backend ->
        val started = CountDownLatch(1)
        backend.run = { epoch, _ ->
            started.countDown()
            while (backend.counter.get() == epoch) Thread.sleep(1)
        }
        val request = launch { engine.generateStream("a", 8, 0f, 1f, 1f).toList() }
        withContext(Dispatchers.IO) { assertTrue(started.await(5, TimeUnit.SECONDS)) }
        withTimeout(5000) { request.cancelAndJoin() }
        assertFalse(engine.isGenerating())
        backend.run = null
        assertTrue(engine.generateStream("b", 8, 0f, 1f, 1f).toList().last().isComplete)
    } }
    @Test fun unloadingStopsActiveInferenceBeforeReleasingModel() = runBlocking { withLoaded { engine, backend ->
        val started = CountDownLatch(1)
        backend.run = { epoch, _ -> started.countDown(); while (backend.counter.get() == epoch) Thread.sleep(1) }
        val request = launch { engine.generateStream("a", 8, 0f, 1f, 1f).toList() }
        withContext(Dispatchers.IO) { assertTrue(started.await(5, TimeUnit.SECONDS)) }
        withTimeout(5000) { assertTrue(engine.unloadModel().isSuccess); request.join() }
        assertFalse(engine.isModelLoaded()); assertEquals(1, backend.unloads)
    } }
    @Test fun memoryAdmissionIncludesRuntimeHeadroomAndRejectsInvalidSizes() {
        val engine = LLMEngine(Backend())
        assertFalse(engine.checkMemoryAvailable(0)); assertFalse(engine.checkMemoryAvailable(-1))
        assertTrue(engine.checkMemoryAvailable(1024L * 1024 * 1024))
        assertFalse(engine.checkMemoryAvailable(3500L * 1024 * 1024))
        assertFalse(engine.checkMemoryAvailable(2048L * 1024 * 1024, is64BitProcess = false))
        assertTrue(engine.checkMemoryAvailable(2048L * 1024 * 1024, is64BitProcess = true))
    }
    @Test fun promptPreparationAndCacheClearingUseInjectedBackend() = runTest { withLoaded { engine, backend ->
        val message = ChatMessage(conversationId = "c", role = "USER", content = "😀", timestamp = 0, tokenCount = 1)
        assertEquals("😀", engine.preparePrompt(listOf(message), "", 64))
        engine.clearCache(); assertEquals(1, backend.clears)
    } }
}
