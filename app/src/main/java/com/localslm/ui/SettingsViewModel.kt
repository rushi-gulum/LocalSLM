package com.localslm.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localslm.data.AppSettings
import com.localslm.data.SettingsDataStore
import com.localslm.data.SettingsPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class SettingsViewModel(private val store: SettingsDataStore) : ViewModel() {
    val settings = store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsPolicy.normalize(AppSettings()))
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private var pending: Job? = null
    private fun save(update: suspend () -> Unit) {
        pending = viewModelScope.launch {
            try { update() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { _error.value = "Could not save settings. Check available device storage and try again." }
        }
    }
    suspend fun awaitPendingChanges() { pending?.join() }
    fun clearError() { _error.value = null }
    fun updateMaxTokens(v: Int) = save { store.updateMaxTokens(v) }
    fun updateTemperature(v: Float) = save { store.updateTemperature(v) }
    fun updateTopP(v: Float) = save { store.updateTopP(v) }
    fun updateRepeatPenalty(v: Float) = save { store.updateRepeatPenalty(v) }
    fun updateContextLength(v: Int) = save { store.updateContextLength(v) }
    fun updateSystemInstruction(v: String) = save { store.updateSystemInstruction(v) }
    fun updateMemoryWindowSize(v: Int) = save { store.updateMemoryWindowSize(v) }
    fun updateStreamingEnabled(v: Boolean) = save { store.updateStreamingEnabled(v) }
    fun updateMemoryEnabled(v: Boolean) = save { store.updateMemoryEnabled(v) }
    fun updateRulesEnabled(v: Boolean) = save { store.updateRulesEnabled(v) }
    fun updateResponseCacheEnabled(v: Boolean) = save { store.updateResponseCacheEnabled(v) }
    fun updateKvCacheEnabled(v: Boolean) = save { store.updateKvCacheEnabled(v) }
    fun updateStopRepetition(v: Boolean) = save { store.updateStopRepetition(v) }
    fun updateInferenceTimeout(v: Int) = save { store.updateInferenceTimeout(v) }
}
