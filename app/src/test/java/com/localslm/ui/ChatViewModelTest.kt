package com.localslm.ui

import android.content.Context
import androidx.lifecycle.ViewModelStore
import com.localslm.*
import com.localslm.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    private data class Request(val max: Int, val temperature: Float, val topP: Float, val penalty: Float,
        val reuse: Boolean, val timeout: Int, val repetition: Boolean)
    @Suppress("UNCHECKED_CAST")
    private fun <T> anyValue(type: Class<T>): T { any(type); return null as T }
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    @Before fun setup() { Dispatchers.setMain(main) }
    @After fun teardown() { Dispatchers.resetMain(); main.close() }

    private class Backend : EngineBackend {
        var loads = 0; var generations = 0; var context = 0; var budget = 0; var history = 0
        var system = ""
        @Volatile var request: Request? = null
        @Volatile var emit: (((String) -> Unit) -> Unit)? = null
        override fun load(path: String, contextLength: Int): Boolean { loads++; context = contextLength; return true }
        override fun unload() = true
        override fun prepare(roles: Array<String>, contents: Array<String>, system: String, budget: Int): String {
            this.budget = budget; this.system = system; history = contents.size; return system + "\n" + contents.joinToString("\n")
        }
        override fun generate(prompt: String, maxTokens: Int, temperature: Float, topP: Float, penalty: Float,
            scope: String, reuseCache: Boolean, timeoutMs: Int, stopRepetition: Boolean, epoch: Long,
            callback: (String) -> Unit): Boolean {
            generations++; request = Request(maxTokens, temperature, topP, penalty, reuseCache, timeoutMs, stopRepetition)
            val action = emit
            if (action == null) callback("नमस्ते 😀\n    code") else action(callback)
            return true
        }
        override fun epoch() = 0L
        override fun stop() {}
        override fun clearCache() {}
        override fun stats() = longArrayOf(0, 5, 5, 0)
        override fun memory() = longArrayOf(1024, 4096, 5120)
    }

    private suspend fun scenario(initial: AppSettings, test: suspend (ChatViewModel, MutableStateFlow<AppSettings>, Backend, MutableList<ChatMessage>) -> Unit) {
        val directory = kotlin.io.path.createTempDirectory("localslm-viewmodel").toFile()
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(directory)
        `when`(context.filesDir).thenReturn(File(directory, "private").apply { mkdirs() })
        val files = FileManager(context)
        val model = File(files.getModelStoragePath(), "fixture.gguf")
        model.writeBytes(ByteBuffer.allocate(2048).order(ByteOrder.LITTLE_ENDIAN).putInt(0x46554747).putInt(3).putLong(10).putLong(5).array())
        files.recordVerifiedHash(model.name, ModelIntegrity.sha256(model))
        val models = mock(ModelManager::class.java)
        `when`(models.getDownloadedModels()).thenReturn(listOf(ModelInfo("fixture", model.name, model.path, model.length(), "F32", 0)))
        val options = MutableStateFlow(initial)
        val store = mock(SettingsDataStore::class.java)
        `when`(store.settings).thenReturn(options)
        val repository = mock(ChatRepository::class.java)
        val saved = mutableListOf<ChatMessage>()
        val conversations = mutableMapOf<String, Conversation>()
        `when`(repository.getConversationsFlow()).thenReturn(flowOf(emptyList()))
        `when`(repository.getMessagesFlow(anyString())).thenReturn(flowOf(emptyList()))
        `when`(repository.getConversation(anyString())).thenAnswer { conversations[it.getArgument(0)] }
        `when`(repository.getMessages(anyString())).thenAnswer { call -> saved.filter { it.conversationId == call.getArgument<String>(0) } }
        doAnswer { saved.add(it.getArgument(0)); Unit }.`when`(repository).insertMessage(anyValue(ChatMessage::class.java))
        doAnswer { val value = it.getArgument<Conversation>(0); conversations[value.id] = value; Unit }.`when`(repository).createConversation(anyValue(Conversation::class.java))
        doAnswer { val value = it.getArgument<Conversation>(0); conversations[value.id] = value; Unit }.`when`(repository).updateConversation(anyValue(Conversation::class.java))
        val backend = Backend()
        val views = ViewModelStore()
        val view = withContext(main) { ChatViewModel(repository, LLMEngine(backend), store, models, files).also { views.put("chat", it) } }
        try {
            if (initial.selectedModelId.isNotBlank()) withTimeout(5000) { view.uiState.first { it.isModelLoaded } }
            test(view, options, backend, saved)
        } finally { withContext(main) { views.clear() }; directory.deleteRecursively() }
    }
    private suspend fun send(view: ChatViewModel, text: String) {
        withContext(main) { view.sendMessage(text) }
        withTimeout(5000) { view.uiState.first { !it.isGenerating } }
        assertNull(view.uiState.value.error)
    }
    @Test fun explicitRulesWorkWithoutLoadingOrCallingAModel() = runBlocking {
        scenario(AppSettings()) { view, _, backend, saved ->
            send(view, "/calc (12+3)*4")
            assertEquals("60", saved.last().content)
            assertEquals(0, backend.loads); assertEquals(0, backend.generations)
        }
    }
    @Test fun exactGreedyRequestsUseCacheAndSystemChangesInvalidateAnswers() = runBlocking {
        scenario(AppSettings(selectedModelId = "fixture", temperature = 0f, memoryEnabled = false)) { view, options, backend, saved ->
            send(view, "Hello"); send(view, "Hello")
            assertEquals(1, backend.generations)
            assertTrue(view.uiState.value.responseSource.contains("Cached"))
            options.value = options.value.copy(systemInstruction = "Use another style")
            send(view, "Hello")
            assertEquals(2, backend.generations)
            assertEquals("नमस्ते 😀\n    code", saved.last().content)
        }
    }
    @Test fun disabledRulesAndCachingReachModelAndMemoryWindowIsApplied() = runBlocking {
        scenario(AppSettings(selectedModelId = "fixture", rulesEnabled = false, responseCacheEnabled = false,
            memoryEnabled = false, memoryWindowSize = 64, temperature = 0f)) { view, _, backend, _ ->
            send(view, "/help"); send(view, "/help")
            assertEquals(2, backend.generations)
            assertEquals(1, backend.history); assertEquals(64, backend.budget)
        }
    }
    @Test fun contextChangeReloadsEngineAndConversationSwitchInvalidatesAnswerCache() = runBlocking {
        scenario(AppSettings(selectedModelId = "fixture", temperature = 0f, memoryEnabled = false)) { view, options, backend, _ ->
            send(view, "Hello")
            options.value = options.value.copy(contextLength = 1024)
            withTimeout(5000) { view.uiState.first { it.isLoadingModel } }
            withTimeout(5000) { view.uiState.first { !it.isLoadingModel } }
            assertEquals(2, backend.loads); assertEquals(1024, backend.context)
            withContext(main) { view.newConversation() }
            withTimeout(5000) { view.uiState.first { !it.isGenerating } }
            send(view, "Hello")
            assertEquals(2, backend.generations)
        }
    }
    @Test fun allSamplingBudgetAndEfficiencyControlsReachTheEngine() = runBlocking {
        scenario(AppSettings(selectedModelId = "fixture", maxTokens = 31, temperature = 0.3f, topP = 0.65f,
            repeatPenalty = 1.35f, memoryWindowSize = 256, kvCacheEnabled = false, stopRepetition = false,
            inferenceTimeoutSeconds = 17, systemInstruction = "Answer in Hindi")) { view, options, backend, _ ->
            send(view, "Hello")
            assertEquals(Request(31, 0.3f, 0.65f, 1.35f, false, 17000, false), backend.request)
            assertEquals("Answer in Hindi", backend.system)
            assertEquals(256, backend.budget)
            options.value = options.value.copy(kvCacheEnabled = true, stopRepetition = true, inferenceTimeoutSeconds = 30)
            send(view, "Continue")
            assertTrue(backend.request!!.reuse); assertTrue(backend.request!!.repetition)
            assertEquals(30000, backend.request!!.timeout); assertEquals(3, backend.history)
            options.value = options.value.copy(memoryEnabled = false)
            send(view, "New topic")
            assertFalse(backend.request!!.reuse); assertEquals(1, backend.history)
        }
    }
    @Test fun streamingSwitchControlsIntermediateTextAndStillSavesTheFullReply() = runBlocking {
        for (streaming in listOf(true, false)) {
            scenario(AppSettings(selectedModelId = "fixture", streamingEnabled = streaming)) { view, _, backend, saved ->
                val started = CountDownLatch(1); val finish = CountDownLatch(1)
                backend.emit = { callback ->
                    callback("Partial "); started.countDown()
                    check(finish.await(5, TimeUnit.SECONDS))
                    callback("complete")
                }
                try {
                    withContext(main) { assertTrue(view.sendMessage("Hello")) }
                    withContext(Dispatchers.IO) { assertTrue(started.await(5, TimeUnit.SECONDS)) }
                    if (streaming) withTimeout(3000) { view.uiState.first { it.currentResponse == "Partial " } }
                    else { delay(100); assertEquals("", view.uiState.value.currentResponse) }
                    finish.countDown()
                    withTimeout(5000) { view.uiState.first { !it.isGenerating } }
                    assertEquals("Partial complete", saved.last().content)
                } finally { finish.countDown() }
            }
        }
    }
    @Test fun disabledCommandsWithoutAModelAreRejectedBeforeSavingOrClearingInput() = runBlocking {
        scenario(AppSettings(rulesEnabled = false)) { view, _, backend, saved ->
            val accepted = withContext(main) { view.sendMessage("/help") }
            assertFalse(accepted); assertTrue(saved.isEmpty()); assertEquals(0, backend.generations)
            assertTrue(view.uiState.value.error!!.contains("enable Offline commands"))
        }
    }
}
