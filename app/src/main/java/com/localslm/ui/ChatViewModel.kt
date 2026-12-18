package com.localslm.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localslm.GenerationStats
import com.localslm.LLMEngine
import com.localslm.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

data class ChatUiState(
    val isModelLoaded: Boolean = false,
    val isLoadingModel: Boolean = false,
    val isGenerating: Boolean = false,
    val currentResponse: String = "",
    val loadedModelName: String = "",
    val responseSource: String = "",
    val error: String? = null,
    val conversationId: String = UUID.randomUUID().toString()
)

class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val llmEngine: LLMEngine,
    private val settingsDataStore: SettingsDataStore,
    private val modelManager: ModelManager,
    private val fileManager: FileManager
) : ViewModel() {
    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState = _uiState.asStateFlow()
    @OptIn(ExperimentalCoroutinesApi::class)
    val messages = _uiState.map { it.conversationId }.distinctUntilChanged().flatMapLatest {
        chatRepository.getMessagesFlow(it)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val conversations = chatRepository.getConversationsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private var currentSettings: AppSettings? = null
    val settings = settingsDataStore.settings.map(SettingsPolicy::normalize).onEach { currentSettings = it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsPolicy.normalize(AppSettings()))
    private var generationJob: Job? = null
    private var loadedConfiguration: Pair<String, Int>? = null
    private var modelIdentity = ""
    private val responseCache = ResponseCache()
    private val configurationMutex = Mutex()

    @OptIn(FlowPreview::class)
    private val modelObserver = viewModelScope.launch {
        settings.map { it.selectedModelId to it.contextLength }.distinctUntilChanged()
            .debounce(300).conflate().collect { configuration -> configureModel(configuration) }
    }

    private suspend fun configureModel(configuration: Pair<String, Int>) {
      configurationMutex.withLock {
        if (configuration == loadedConfiguration && llmEngine.isModelLoaded()) return
        _uiState.update { it.copy(isLoadingModel = true, error = null) }
        llmEngine.requestStop()
        generationJob?.cancelAndJoin()
        responseCache.clear()
        try {
            llmEngine.unloadModel().getOrThrow()
            loadedConfiguration = null
            modelIdentity = ""
            _uiState.update { it.copy(isModelLoaded = false, loadedModelName = "", responseSource = "") }
            if (configuration.first.isBlank()) return
            val model = withContext(Dispatchers.IO) { modelManager.getDownloadedModels().find { it.id == configuration.first } }
                ?: error("Selected model is missing. Select or import a model again.")
            withContext(Dispatchers.IO) {
                val jobContext = currentCoroutineContext()
                val validation = fileManager.validateTrustedModel(model.path) { jobContext.ensureActive() }
                check(validation is FileValidationResult.Valid) { (validation as FileValidationResult.Invalid).reason }
                val catalogModel = PredefinedModels.RECOMMENDED_MODELS.find { PredefinedModels.getFilenameForModel(it) == model.name }
                val profile = DeviceProfile(0, llmEngine.getMemoryUsage().availableMB * 1024 * 1024,
                    Long.MAX_VALUE, modelManager.is64BitProcess(), emptyList())
                val fit = DeviceCompatibility.assess(profile, model.sizeBytes, configuration.second, catalogModel?.kvBytesPerToken ?: 0)
                check(fit.canRun) { DeviceCompatibility.loadProblem(fit, profile.availableRamBytes) ?: "Insufficient RAM" }
            }
            llmEngine.loadModel(model.path, configuration.second).getOrThrow()
            loadedConfiguration = configuration
            modelIdentity = "${model.path}:${model.sizeBytes}:${model.downloadDate}"
            _uiState.update { it.copy(isModelLoaded = true, loadedModelName = model.name) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { _uiState.update { it.copy(error = e.message ?: "Cannot load model") } }
        finally { _uiState.update { it.copy(isLoadingModel = false) } }
      }
    }

    fun loadSelectedModel() {
        viewModelScope.launch {
            val selected = settingsDataStore.settings.first()
            configureModel(selected.selectedModelId to selected.contextLength)
        }
    }

    fun sendMessage(text: String): Boolean {
        if (text.isBlank() || _uiState.value.isGenerating || _uiState.value.isLoadingModel) return false
        if (text.toByteArray(Charsets.UTF_8).size > InferencePolicy.MAX_INPUT_BYTES) {
            _uiState.update { it.copy(error = "Message exceeds the 128 KiB input limit") }; return false
        }
        val preferences = currentSettings
        if (preferences == null) {
            _uiState.update { it.copy(error = "App settings are loading. Try again in a moment.") }; return false
        }
        if (!_uiState.value.isModelLoaded && !(preferences.rulesEnabled && OfflineRules.recognizes(text))) {
            _uiState.update { it.copy(error = "Select a model to chat, or enable Offline commands in Settings and try /help.") }
            return false
        }
        val conversationId = _uiState.value.conversationId
        _uiState.update { it.copy(isGenerating = true, currentResponse = "", responseSource = "", error = null) }
        generationJob = viewModelScope.launch {
            try {
                val options = SettingsPolicy.normalize(settingsDataStore.settings.first())
                val ruleAnswer = if (options.rulesEnabled) OfflineRules.answer(text) else null
                if (ruleAnswer == null) {
                    check(llmEngine.isModelLoaded() && loadedConfiguration == (options.selectedModelId to options.contextLength)) {
                        "Select a verified model first, or enable Offline commands in Settings."
                    }
                }
                val oldConversation = chatRepository.getConversation(conversationId)
                val now = System.currentTimeMillis()
                val conversation = oldConversation ?: Conversation(conversationId, text.take(50),
                    _uiState.value.loadedModelName, now, now, 0).also { chatRepository.createConversation(it) }
                chatRepository.insertMessage(ChatMessage(conversationId = conversationId, role = "USER", content = text,
                    timestamp = now, tokenCount = PromptTemplate.estimateTokenCount(text)))
                val history = chatRepository.getMessages(conversationId)
                var stats: GenerationStats? = null
                val response: String
                if (ruleAnswer != null) {
                    response = ruleAnswer
                    _uiState.update { it.copy(responseSource = "Offline rule · no model inference") }
                } else {
                    val budget = InferencePolicy.budget(options)
                    val context = if (options.memoryEnabled) history.takeLast(256) else listOf(history.last())
                    val prompt = llmEngine.preparePrompt(context, options.systemInstruction, budget.promptTokens)
                    val key = ResponseCache.key(conversationId, modelIdentity, prompt, options, budget.outputTokens)
                    val eligible = options.responseCacheEnabled && options.temperature == 0f
                    val cached = if (eligible) responseCache.get(key) else null
                    if (cached != null) {
                        response = cached
                        _uiState.update { it.copy(responseSource = "Cached answer · no model inference") }
                    } else {
                        val builder = StringBuilder()
                        var lastUpdate = 0L
                        llmEngine.generateStream(prompt, budget.outputTokens, options.temperature, options.topP,
                            options.repeatPenalty, conversationId, options.kvCacheEnabled && options.memoryEnabled,
                            options.inferenceTimeoutSeconds * 1000, options.stopRepetition).collect { token ->
                            if (token.isComplete) stats = token.stats else builder.append(token.text)
                            val tick = System.currentTimeMillis()
                            if (options.streamingEnabled && tick - lastUpdate >= 50) {
                                _uiState.update { it.copy(currentResponse = builder.toString()) }; lastUpdate = tick
                            }
                        }
                        // llama.cpp already returns decoded text. Preserve accents, emoji and code indentation.
                        response = builder.toString()
                        if (eligible && stats?.stopReason == 0 && response.isNotBlank()) responseCache.put(key, response)
                        val result = stats
                        _uiState.update { it.copy(responseSource = "Local model · ${result?.reusedTokens ?: 0} input tokens reused",
                            error = when (result?.stopReason) {
                                2 -> "Generation stopped"
                                3 -> "Inference time limit reached"
                                4 -> "Stopped repeated output"
                                else -> null
                            }) }
                    }
                }
                currentCoroutineContext().ensureActive()
                if (response.isNotBlank()) {
                    chatRepository.insertMessage(ChatMessage(conversationId = conversationId, role = "ASSISTANT",
                        content = response, timestamp = System.currentTimeMillis(),
                        tokenCount = stats?.generatedTokens ?: PromptTemplate.estimateTokenCount(response)))
                }
                chatRepository.updateConversation(conversation.copy(lastMessageAt = System.currentTimeMillis(),
                    modelName = _uiState.value.loadedModelName, messageCount = history.size + if (response.isBlank()) 0 else 1))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _uiState.update { it.copy(error = e.message ?: "Generation failed") } }
            finally {
                if (_uiState.value.conversationId == conversationId)
                    _uiState.update { it.copy(isGenerating = false, currentResponse = "") }
            }
        }
        return true
    }

    fun stopGeneration() = llmEngine.requestStop()
    fun newConversation() = switchConversation(UUID.randomUUID().toString())
    fun switchConversation(conversationId: String) {
        llmEngine.requestStop()
        val previous = generationJob
        previous?.cancel()
        responseCache.clear()
        _uiState.update { it.copy(conversationId = conversationId, currentResponse = "", responseSource = "", isGenerating = previous?.isCompleted == false, error = null) }
        viewModelScope.launch {
            previous?.join()
            llmEngine.clearCache()
            if (_uiState.value.conversationId == conversationId) _uiState.update { it.copy(isGenerating = false) }
        }
    }
    fun clearError() { _uiState.update { it.copy(error = null) } }
    fun deleteConversation(conversation: Conversation) {
        viewModelScope.launch {
            if (_uiState.value.conversationId == conversation.id) {
                llmEngine.requestStop(); generationJob?.cancelAndJoin(); newConversation()
            }
            responseCache.clear()
            chatRepository.deleteConversation(conversation)
        }
    }
    override fun onCleared() {
        llmEngine.requestStop(); generationJob?.cancel(); responseCache.clear()
        super.onCleared()
    }
}
