package com.localslm.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localslm.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

class ModelDownloadViewModel(
    private val modelManager: ModelManager,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val _recommendedModels = MutableStateFlow<List<PredefinedModel>>(emptyList())
    val recommendedModels: StateFlow<List<PredefinedModel>> = _recommendedModels.asStateFlow()

    private val _downloadedModels = MutableStateFlow<List<ModelInfo>>(emptyList())
    val downloadedModels: StateFlow<List<ModelInfo>> = _downloadedModels.asStateFlow()

    private val _downloadProgress = MutableStateFlow<DownloadProgress?>(null)
    val downloadProgress: StateFlow<DownloadProgress?> = _downloadProgress.asStateFlow()

    private val _currentDownloadId = MutableStateFlow<String?>(null)
    val currentDownloadId: StateFlow<String?> = _currentDownloadId.asStateFlow()

    private val _selectedModelId = MutableStateFlow("")
    val selectedModelId: StateFlow<String> = _selectedModelId.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _lastFailedModelId = MutableStateFlow<String?>(null)
    val lastFailedModelId: StateFlow<String?> = _lastFailedModelId.asStateFlow()

    private var currentWorkId: UUID? = null

    init {
        _recommendedModels.value = modelManager.getRecommendedModels()
        loadDownloadedModels()
        viewModelScope.launch {
            settingsDataStore.settings.collect { settings ->
                _selectedModelId.value = settings.selectedModelId
            }
        }
    }

    private fun loadDownloadedModels() {
        viewModelScope.launch {
            _downloadedModels.value = modelManager.getDownloadedModels()
        }
    }

    fun downloadPredefinedModel(modelId: String) {
        viewModelScope.launch {
            val result = modelManager.downloadPredefinedModel(modelId)
            result.onSuccess { workId ->
                currentWorkId = workId
                _currentDownloadId.value = modelId
                modelManager.observeDownloadProgress(workId).collect { progress ->
                    _downloadProgress.value = progress
                    when (progress.status) {
                        DownloadStatus.COMPLETED -> {
                            _currentDownloadId.value = null
                            currentWorkId = null
                            loadDownloadedModels()
                        }
                        DownloadStatus.FAILED -> {
                            _currentDownloadId.value = null
                            _lastFailedModelId.value = modelId
                            currentWorkId = null
                            _error.value = progress.errorMessage ?: "Download failed"
                        }
                        else -> {}
                    }
                }
            }.onFailure { e ->
                _currentDownloadId.value = null
                _error.value = "Download error: ${e.message}"
            }
        }
    }

    fun downloadCustomModel(url: String) {
        viewModelScope.launch {
            val result = modelManager.downloadModel(url)
            result.onSuccess { workId ->
                currentWorkId = workId
                _currentDownloadId.value = "custom"
                modelManager.observeDownloadProgress(workId).collect { progress ->
                    _downloadProgress.value = progress
                    when (progress.status) {
                        DownloadStatus.COMPLETED -> {
                            _currentDownloadId.value = null
                            currentWorkId = null
                            loadDownloadedModels()
                        }
                        DownloadStatus.FAILED -> {
                            _currentDownloadId.value = null
                            currentWorkId = null
                            _error.value = progress.errorMessage ?: "Download failed"
                        }
                        else -> {}
                    }
                }
            }.onFailure { e ->
                _currentDownloadId.value = null
                _error.value = "Invalid URL: ${e.message}"
            }
        }
    }

    fun cancelDownload() {
        currentWorkId?.let { workId ->
            modelManager.cancelDownload(workId)
            _currentDownloadId.value = null
            _downloadProgress.value = null
            currentWorkId = null
        }
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch {
            modelManager.deleteModel(modelId).onSuccess {
                loadDownloadedModels()
                // If deleted model was selected, clear selection
                if (_selectedModelId.value == modelId) {
                    settingsDataStore.updateSelectedModelId("")
                }
            }.onFailure { e ->
                _error.value = "Delete failed: ${e.message}"
            }
        }
    }

    fun selectModel(modelId: String) {
        viewModelScope.launch {
            settingsDataStore.updateSelectedModelId(modelId)
            _selectedModelId.value = modelId
        }
    }

    fun retryDownload() {
        val modelId = _lastFailedModelId.value ?: return
        _lastFailedModelId.value = null
        _error.value = null
        downloadPredefinedModel(modelId)
    }

    fun clearError() {
        _error.value = null
    }
}
