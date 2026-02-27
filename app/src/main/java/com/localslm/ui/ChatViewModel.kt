package com.localslm.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localslm.LLMEngine
import com.localslm.data.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

data class ChatUiState(
    val isModelLoaded: Boolean = false,
    val isLoadingModel: Boolean = false,
    val isGenerating: Boolean = false,
    val currentResponse: String = "",
    val loadedModelName: String = "",
    val error: String? = null,
    val conversationId: String = UUID.randomUUID().toString()
)

// Pre-compiled regexes to avoid recompilation on every call
private val CONTROL_CHARS_REGEX = Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]")
private val BPE_RANGE_REGEX = Regex("[\\u0100-\\u0143]")
private val MULTI_SPACE_REGEX = Regex(" {2,}")

/**
 * Lightweight per-token sanitizer: fast char replacements only.
 * Does NOT trim or collapse spaces — preserves word boundaries between tokens.
 */
private fun sanitizeToken(text: String): String {
    if (text.isEmpty()) return text
    return text
        .replace('\u0120', ' ')
        .replace('\u010A', '\n')
        .replace('\u2581', ' ')
}

/**
 * Full sanitizer for the completed response.
 * Applies regex cleanup, space collapsing, and trim.
 */
private fun sanitizeFullResponse(text: String): String {
    if (text.isBlank()) return text
    return text
        .replace(CONTROL_CHARS_REGEX, "")
        .replace('\u0120', ' ')
        .replace('\u010A', '\n')
        .replace(BPE_RANGE_REGEX, "")
        .replace('\u2581', ' ')
        .replace(MULTI_SPACE_REGEX, " ")
        .trim()
}

class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val llmEngine: LLMEngine,
    private val settingsDataStore: SettingsDataStore,
    private val modelManager: ModelManager,
    private val fileManager: FileManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val messages: StateFlow<List<ChatMessage>> =
        _uiState.flatMapLatest { state ->
            chatRepository.getMessagesFlow(state.conversationId)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversations: StateFlow<List<Conversation>> =
        chatRepository.getConversationsFlow()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    private var generationJob: Job? = null
    private var currentModelPath: String? = null

    init {
        // Auto-load selected model on settings change
        viewModelScope.launch {
            settingsDataStore.settings.collect { s ->
                if (s.selectedModelId.isNotBlank() && !llmEngine.isModelLoaded()) {
                    tryLoadModel(s.selectedModelId, s.contextLength)
                }
            }
        }
    }

    private suspend fun tryLoadModel(modelId: String, contextLength: Int) {
        val models = modelManager.getDownloadedModels()
        val model = models.find { it.id == modelId } ?: return

        _uiState.update { it.copy(isLoadingModel = true, error = null) }

        // Memory check
        if (!llmEngine.checkMemoryAvailable(model.sizeBytes)) {
            _uiState.update {
                it.copy(isLoadingModel = false, error = "Insufficient memory for this model")
            }
            return
        }

        // Validate file
        val validation = fileManager.validateModelFile(model.path)
        if (validation is FileValidationResult.Invalid) {
            _uiState.update {
                it.copy(isLoadingModel = false, error = "Model file corrupted: ${validation.reason}")
            }
            return
        }

        // If another model is loaded, unload first
        if (llmEngine.isModelLoaded()) {
            llmEngine.unloadModel()
        }

        val result = llmEngine.loadModel(model.path, contextLength)
        result.onSuccess {
            currentModelPath = model.path
            _uiState.update {
                it.copy(
                    isModelLoaded = true,
                    isLoadingModel = false,
                    loadedModelName = model.name,
                    error = null
                )
            }
        }.onFailure { e ->
            _uiState.update {
                it.copy(isLoadingModel = false, error = "Failed to load model: ${e.message}")
            }
        }
    }

    fun loadSelectedModel() {
        viewModelScope.launch {
            val s = settings.value
            if (s.selectedModelId.isNotBlank()) {
                tryLoadModel(s.selectedModelId, s.contextLength)
            }
        }
    }

    fun sendMessage(text: String) {
        if (text.isBlank() || _uiState.value.isGenerating) return

        val convId = _uiState.value.conversationId
        val s = settings.value

        viewModelScope.launch {
            // Create conversation only if it doesn't already exist (first message)
            val existing = chatRepository.getMessages(convId)
            if (existing.isEmpty()) {
                val title = text.take(50).let { if (text.length > 50) "$it..." else it }
                chatRepository.createConversation(
                    Conversation(
                        id = convId,
                        title = title,
                        modelName = _uiState.value.loadedModelName,
                        createdAt = System.currentTimeMillis(),
                        lastMessageAt = System.currentTimeMillis(),
                        messageCount = 0
                    )
                )
            }

            // Save user message
            val userMsg = ChatMessage(
                conversationId = convId,
                role = "USER",
                content = text,
                timestamp = System.currentTimeMillis(),
                tokenCount = PromptTemplate.estimateTokenCount(text)
            )
            chatRepository.insertMessage(userMsg)

            // Build prompt
            val allMessages = chatRepository.getMessages(convId)
            val contextMessages = if (s.memoryEnabled) {
                PromptTemplate.trimToContextWindow(allMessages, s.contextLength, s.systemInstruction)
            } else {
                listOf(allMessages.last())
            }

            val modelFamily = PromptTemplate.detectFamily(_uiState.value.loadedModelName)
            val prompt = PromptTemplate.formatPrompt(contextMessages, s.systemInstruction, modelFamily)

            Log.d("ChatVM", "Prompt: family=$modelFamily, sysInst=${s.systemInstruction.take(50).ifBlank { "(none)" }}, msgs=${contextMessages.size}, promptLen=${prompt.length}")

            // Generate
            _uiState.update { it.copy(isGenerating = true, currentResponse = "", error = null) }

            generationJob = launch {
                val responseBuilder = StringBuilder(1024)
                var lastUiUpdateTime = 0L
                val uiUpdateIntervalMs = 50L // Throttle UI updates to every 50ms
                try {
                    llmEngine.generateStream(
                        prompt = prompt,
                        maxTokens = s.maxTokens,
                        temperature = s.temperature,
                        topP = s.topP,
                        repeatPenalty = s.repeatPenalty
                    ).collect { token ->
                        if (!token.isComplete) {
                            // Sanitize only the new token (O(1)) instead of entire response (O(n))
                            responseBuilder.append(sanitizeToken(token.text))
                            // Throttle UI updates to avoid excessive recomposition
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdateTime >= uiUpdateIntervalMs) {
                                lastUiUpdateTime = now
                                _uiState.update {
                                    it.copy(currentResponse = responseBuilder.toString())
                                }
                            }
                        }
                    }
                    // Final UI update to ensure all tokens are displayed
                    _uiState.update {
                        it.copy(currentResponse = responseBuilder.toString())
                    }
                } catch (e: Exception) {
                    if (responseBuilder.isEmpty()) {
                        _uiState.update { it.copy(error = "Generation failed: ${e.message}") }
                    }
                }

                val responseText = sanitizeFullResponse(responseBuilder.toString())

                // Quality check on completed response
                if (responseText.isNotBlank()) {
                    val qualityReport = ResponseQualityChecker.analyze(responseText, text)
                    Log.d("QualityCheck",
                        "Score=${qualityReport.score}, rep=${qualityReport.hasRepetition}, coherent=${qualityReport.isCoherent}")
                    if (qualityReport.score < 0.5f) {
                        _uiState.update { it.copy(
                            error = "Response quality may be low: ${qualityReport.repetitionDetail ?: qualityReport.coherenceDetail ?: ""}"
                        ) }
                    }
                }

                // Save assistant message
                if (responseText.isNotBlank()) {
                    val assistantMsg = ChatMessage(
                        conversationId = convId,
                        role = "ASSISTANT",
                        content = responseText,
                        timestamp = System.currentTimeMillis(),
                        tokenCount = PromptTemplate.estimateTokenCount(responseText)
                    )
                    chatRepository.insertMessage(assistantMsg)

                    // Update conversation metadata
                    chatRepository.updateConversation(
                        Conversation(
                            id = convId,
                            title = messages.value.firstOrNull { it.role == "USER" }?.content?.take(50) ?: "",
                            modelName = _uiState.value.loadedModelName,
                            createdAt = System.currentTimeMillis(),
                            lastMessageAt = System.currentTimeMillis(),
                            messageCount = messages.value.size + 1
                        )
                    )
                }

                _uiState.update { it.copy(isGenerating = false, currentResponse = "") }
            }
        }
    }

    fun stopGeneration() {
        viewModelScope.launch {
            llmEngine.stopGeneration()
        }
    }

    fun newConversation() {
        generationJob?.cancel()
        _uiState.update {
            it.copy(
                conversationId = UUID.randomUUID().toString(),
                currentResponse = "",
                isGenerating = false,
                error = null
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun setMessageFeedback(messageId: Long, feedback: Int?) {
        viewModelScope.launch {
            chatRepository.updateMessageFeedback(messageId, feedback)
        }
    }

    fun switchConversation(conversationId: String) {
        generationJob?.cancel()
        _uiState.update {
            it.copy(
                conversationId = conversationId,
                currentResponse = "",
                isGenerating = false,
                error = null
            )
        }
    }

    fun deleteConversation(conversation: Conversation) {
        viewModelScope.launch {
            chatRepository.deleteConversation(conversation)
            if (_uiState.value.conversationId == conversation.id) {
                newConversation()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        generationJob?.cancel()
    }
}
