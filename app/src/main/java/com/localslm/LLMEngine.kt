package com.localslm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LLMEngine {

    companion object {
        init {
            System.loadLibrary("native-lib")
        }

        val instance: LLMEngine by lazy { LLMEngine() }
    }

    private val isModelLoadedFlag = AtomicBoolean(false)
    private val isGeneratingFlag = AtomicBoolean(false)

    private external fun nativeLoadModel(path: String, contextLength: Int): Boolean
    private external fun nativeUnloadModel(): Boolean
    private external fun nativeGenerate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        repeatPenalty: Float,
        callback: (String) -> Unit
    ): Boolean
    private external fun nativeStopGeneration(): Boolean
    private external fun nativeGetMemoryUsage(): LongArray

    suspend fun loadModel(modelPath: String, contextLength: Int = 2048): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                if (isModelLoadedFlag.get()) {
                    return@withContext Result.failure(
                        IllegalStateException("A model is already loaded. Unload it first.")
                    )
                }
                val success = nativeLoadModel(modelPath, contextLength)
                if (success) {
                    isModelLoadedFlag.set(true)
                    Result.success(Unit)
                } else {
                    Result.failure(Exception("Failed to load model from: $modelPath"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun unloadModel(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (!isModelLoadedFlag.get()) {
                return@withContext Result.failure(
                    IllegalStateException("No model is currently loaded.")
                )
            }
            val success = nativeUnloadModel()
            if (success) {
                isModelLoadedFlag.set(false)
                Result.success(Unit)
            } else {
                Result.failure(Exception("Failed to unload model"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun isModelLoaded(): Boolean = isModelLoadedFlag.get()
    fun isGenerating(): Boolean = isGeneratingFlag.get()

    fun generateStream(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        repeatPenalty: Float
    ): Flow<GenerationToken> = callbackFlow<GenerationToken> {
        if (!isModelLoadedFlag.get()) {
            throw IllegalStateException("No model is loaded. Load a model first.")
        }
        if (isGeneratingFlag.getAndSet(true)) {
            throw IllegalStateException("Generation is already in progress.")
        }

        val tokenCount = AtomicInteger(0)

        val job = launch(Dispatchers.IO) {
            try {
                val success = nativeGenerate(
                    prompt = prompt,
                    maxTokens = maxTokens,
                    temperature = temperature,
                    topP = topP,
                    repeatPenalty = repeatPenalty
                ) { tokenText ->
                    val count = tokenCount.incrementAndGet()
                    // Use trySend with buffered channel (buffer added via .buffer() below)
                    val result = trySend(GenerationToken(text = tokenText, isComplete = false, tokenCount = count))
                    if (result.isFailure) {
                        // Channel closed or full — stop generation
                        nativeStopGeneration()
                    }
                }

                trySend(GenerationToken(text = "", isComplete = true, tokenCount = tokenCount.get()))

                if (!success) {
                    close(Exception("Generation failed"))
                } else {
                    close()
                }
            } catch (e: Exception) {
                close(e)
            } finally {
                isGeneratingFlag.set(false)
            }
        }

        awaitClose {
            nativeStopGeneration()
            job.cancel()
            // isGeneratingFlag is cleared in the job's finally block
        }
    }.buffer(capacity = 256, onBufferOverflow = BufferOverflow.SUSPEND)

    suspend fun stopGeneration(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (!isGeneratingFlag.get()) {
                return@withContext Result.failure(
                    IllegalStateException("No generation is in progress.")
                )
            }
            val success = nativeStopGeneration()
            if (success) Result.success(Unit)
            else Result.failure(Exception("Failed to stop generation"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun getMemoryUsage(): MemoryInfo {
        val arr = nativeGetMemoryUsage()
        return MemoryInfo(usedMB = arr[0], availableMB = arr[1], totalMB = arr[2])
    }

    fun checkMemoryAvailable(modelSizeBytes: Long): Boolean {
        val memInfo = getMemoryUsage()
        val modelSizeMB = modelSizeBytes / (1024 * 1024)
        return modelSizeMB <= (memInfo.availableMB * 0.8)
    }
}

data class GenerationToken(
    val text: String,
    val isComplete: Boolean,
    val tokenCount: Int
)

data class MemoryInfo(
    val usedMB: Long,
    val availableMB: Long,
    val totalMB: Long
)
