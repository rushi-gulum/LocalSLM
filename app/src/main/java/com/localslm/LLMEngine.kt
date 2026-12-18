package com.localslm

import com.localslm.data.ChatMessage
import com.localslm.data.DeviceCompatibility
import com.localslm.data.DeviceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Injectable boundary: desktop tests never load an Android shared library. */
interface EngineBackend {
    fun load(path: String, contextLength: Int): Boolean
    fun unload(): Boolean
    fun prepare(roles: Array<String>, contents: Array<String>, system: String, budget: Int): String
    fun generate(prompt: String, maxTokens: Int, temperature: Float, topP: Float, penalty: Float,
                 scope: String, reuseCache: Boolean, timeoutMs: Int, stopRepetition: Boolean,
                 epoch: Long, callback: (String) -> Unit): Boolean
    fun epoch(): Long
    fun stop()
    fun clearCache()
    fun stats(): LongArray
    fun memory(): LongArray
}

class JniBackend : EngineBackend {
    companion object {
        private val loadFailure = try { System.loadLibrary("native-lib"); null }
            catch (error: LinkageError) { error }
    }
    private fun requireNative() {
        check(loadFailure == null) { "The local inference library could not load on this device. Install the universal Android APK for Android 10 or newer." }
    }
    private external fun nativeLoadModel(path: String, contextLength: Int): Boolean
    private external fun nativeUnloadModel(): Boolean
    private external fun nativePreparePrompt(roles: Array<String>, contents: Array<String>, system: String, budget: Int): String
    private external fun nativeGenerate(prompt: String, maxTokens: Int, temperature: Float, topP: Float,
        penalty: Float, scope: String, reuseCache: Boolean, timeoutMs: Int, stopRepetition: Boolean,
        epoch: Long, callback: (String) -> Unit): Boolean
    private external fun nativeEpoch(): Long
    private external fun nativeStop()
    private external fun nativeClearCache()
    private external fun nativeStats(): LongArray
    private external fun nativeMemory(): LongArray
    override fun load(path: String, contextLength: Int): Boolean { requireNative(); return nativeLoadModel(path, contextLength) }
    override fun unload() = if (loadFailure == null) nativeUnloadModel() else true
    override fun prepare(roles: Array<String>, contents: Array<String>, system: String, budget: Int) =
        run { requireNative(); nativePreparePrompt(roles, contents, system, budget) }
    override fun generate(prompt: String, maxTokens: Int, temperature: Float, topP: Float, penalty: Float,
        scope: String, reuseCache: Boolean, timeoutMs: Int, stopRepetition: Boolean, epoch: Long,
        callback: (String) -> Unit): Boolean { requireNative(); return nativeGenerate(prompt, maxTokens, temperature, topP, penalty,
            scope, reuseCache, timeoutMs, stopRepetition, epoch, callback) }
    override fun epoch() = if (loadFailure == null) nativeEpoch() else 0L
    override fun stop() { if (loadFailure == null) nativeStop() }
    override fun clearCache() { if (loadFailure == null) nativeClearCache() }
    override fun stats(): LongArray { requireNative(); return nativeStats() }
    override fun memory(): LongArray { requireNative(); return nativeMemory() }
}

class LLMEngine(
    private val backend: EngineBackend = JniBackend(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    companion object { val instance: LLMEngine by lazy { LLMEngine() } }
    private val operations = Mutex()
    private val loaded = AtomicBoolean(false)
    private val generating = AtomicBoolean(false)

    suspend fun loadModel(modelPath: String, contextLength: Int = 2048): Result<Unit> = withContext(dispatcher) {
        operations.withLock {
            try {
                check(!loaded.get()) { "A model is already loaded. Unload it first." }
                require(contextLength in 512..8192) { "Invalid context capacity" }
                require(modelPath.endsWith(".gguf", true) && File(modelPath).isFile) { "Model file does not exist or is not GGUF" }
                check(backend.load(modelPath, contextLength)) { "Failed to load model" }
                loaded.set(true)
                Result.success(Unit)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }
    }

    suspend fun unloadModel(): Result<Unit> {
        backend.stop()
        return withContext(dispatcher) {
            operations.withLock {
                try {
                    check(backend.unload()) { "Failed to unload model" }
                    loaded.set(false)
                    Result.success(Unit)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Result.failure(e) }
            }
        }
    }

    suspend fun clearCache() = withContext(dispatcher) { operations.withLock { backend.clearCache() } }
    fun isModelLoaded(): Boolean = loaded.get()
    fun isGenerating(): Boolean = generating.get()

    suspend fun preparePrompt(messages: List<ChatMessage>, system: String, budget: Int): String =
        withContext(dispatcher) {
            operations.withLock {
                check(loaded.get()) { "Load a model first" }
                require(messages.isNotEmpty())
                backend.prepare(messages.map { if (it.role == "USER") "user" else "assistant" }.toTypedArray(),
                    messages.map { it.content }.toTypedArray(), system, budget)
            }
        }

    fun generateStream(prompt: String, maxTokens: Int, temperature: Float, topP: Float, repeatPenalty: Float,
        cacheScope: String = "", reuseCache: Boolean = false, timeoutMs: Int = 60000,
        stopRepetition: Boolean = true): Flow<GenerationToken> = callbackFlow {
        check(loaded.get()) { "No model is loaded. Load a model first." }
        check(!generating.getAndSet(true)) { "Generation is already in progress." }
        val epoch = try { backend.epoch() } catch (e: Exception) { generating.set(false); throw e }
        val finished = AtomicBoolean(false)
        var failure: Throwable? = null
        val job = launch(dispatcher) {
            try {
                operations.withLock {
                    check(loaded.get()) { "The model was unloaded" }
                    val success = backend.generate(prompt, maxTokens, temperature, topP.coerceIn(0.001f, 1f),
                        repeatPenalty, cacheScope, reuseCache, timeoutMs, stopRepetition, epoch) { text ->
                        // Blocking send on the IO producer gives backpressure without dropping text.
                        if (trySendBlocking(GenerationToken(text)).isFailure) backend.stop()
                    }
                    check(success) { "Generation failed" }
                    val values = backend.stats()
                    trySendBlocking(GenerationToken("", isComplete = true, stats = GenerationStats(
                        values[0].toInt(), values[1].toInt(), values[2].toInt(), values[3].toInt())))
                }
            } catch (e: Exception) { failure = e }
            finally { finished.set(true) }
        }
        job.invokeOnCompletion { cause ->
            finished.set(true)
            generating.set(false)
            close(failure ?: cause)
        }
        awaitClose { if (!finished.get()) backend.stop(); job.cancel() }
    }.buffer(64)

    fun requestStop() = backend.stop()
    suspend fun stopGeneration(): Result<Unit> {
        backend.stop()
        return Result.success(Unit)
    }
    fun getMemoryUsage(): MemoryInfo {
        val values = backend.memory()
        return MemoryInfo(values[0], values[1], values[2])
    }
    fun checkMemoryAvailable(modelSizeBytes: Long, contextLength: Int = 2048,
        kvBytesPerToken: Long = 0, is64BitProcess: Boolean = true): Boolean {
        if (modelSizeBytes <= 0 || modelSizeBytes > com.localslm.data.ModelIntegrity.MAX_MODEL_BYTES) return false
        val available = getMemoryUsage().availableMB
        return DeviceCompatibility.assess(DeviceProfile(0, available * 1024 * 1024, Long.MAX_VALUE,
            is64BitProcess, emptyList()), modelSizeBytes, contextLength, kvBytesPerToken).canRun
    }
}

data class GenerationStats(val reusedTokens: Int = 0, val evaluatedTokens: Int = 0,
    val generatedTokens: Int = 0, val stopReason: Int = 0)
data class GenerationToken(val text: String, val isComplete: Boolean = false,
    val tokenCount: Int = 0, val stats: GenerationStats? = null)
data class MemoryInfo(val usedMB: Long, val availableMB: Long, val totalMB: Long)
