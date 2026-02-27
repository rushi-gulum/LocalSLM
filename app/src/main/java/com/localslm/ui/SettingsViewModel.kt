package com.localslm.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localslm.data.AppSettings
import com.localslm.data.SettingsDataStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    fun updateMaxTokens(value: Int) {
        viewModelScope.launch { settingsDataStore.updateMaxTokens(value) }
    }

    fun updateTemperature(value: Float) {
        viewModelScope.launch { settingsDataStore.updateTemperature(value) }
    }

    fun updateTopP(value: Float) {
        viewModelScope.launch { settingsDataStore.updateTopP(value) }
    }

    fun updateRepeatPenalty(value: Float) {
        viewModelScope.launch { settingsDataStore.updateRepeatPenalty(value) }
    }

    fun updateContextLength(value: Int) {
        viewModelScope.launch { settingsDataStore.updateContextLength(value) }
    }

    fun updateSystemInstruction(value: String) {
        viewModelScope.launch { settingsDataStore.updateSystemInstruction(value) }
    }

    fun updateMemoryWindowSize(value: Int) {
        viewModelScope.launch { settingsDataStore.updateMemoryWindowSize(value) }
    }

    fun updateStreamingEnabled(value: Boolean) {
        viewModelScope.launch { settingsDataStore.updateStreamingEnabled(value) }
    }

    fun updateMemoryEnabled(value: Boolean) {
        viewModelScope.launch { settingsDataStore.updateMemoryEnabled(value) }
    }
}
