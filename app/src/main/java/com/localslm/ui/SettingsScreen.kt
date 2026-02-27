package com.localslm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Generation Parameters
            Text("Generation Parameters", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            SettingsSlider(
                label = "Max Tokens",
                value = settings.maxTokens.toFloat(),
                range = 64f..4096f,
                steps = 0,
                display = "${settings.maxTokens}",
                onValueChange = { viewModel.updateMaxTokens(it.roundToInt()) }
            )

            SettingsSlider(
                label = "Temperature",
                value = settings.temperature,
                range = 0f..2f,
                steps = 0,
                display = "%.2f".format(settings.temperature),
                onValueChange = { viewModel.updateTemperature(it) }
            )

            SettingsSlider(
                label = "Top-P",
                value = settings.topP,
                range = 0f..1f,
                steps = 0,
                display = "%.2f".format(settings.topP),
                onValueChange = { viewModel.updateTopP(it) }
            )

            SettingsSlider(
                label = "Repeat Penalty",
                value = settings.repeatPenalty,
                range = 1f..2f,
                steps = 0,
                display = "%.2f".format(settings.repeatPenalty),
                onValueChange = { viewModel.updateRepeatPenalty(it) }
            )

            Divider()

            // Context
            Text("Context", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            SettingsSlider(
                label = "Context Length",
                value = settings.contextLength.toFloat(),
                range = 512f..8192f,
                steps = 0,
                display = "${settings.contextLength}",
                onValueChange = { viewModel.updateContextLength(it.roundToInt()) }
            )

            SettingsSlider(
                label = "Memory Window",
                value = settings.memoryWindowSize.toFloat(),
                range = 512f..8192f,
                steps = 0,
                display = "${settings.memoryWindowSize}",
                onValueChange = { viewModel.updateMemoryWindowSize(it.roundToInt()) }
            )

            Divider()

            // Toggles
            Text("Features", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            SettingsToggle(
                label = "Streaming",
                description = "Show tokens as they generate",
                checked = settings.streamingEnabled,
                onCheckedChange = { viewModel.updateStreamingEnabled(it) }
            )

            SettingsToggle(
                label = "Chat Memory",
                description = "Retain conversation context",
                checked = settings.memoryEnabled,
                onCheckedChange = { viewModel.updateMemoryEnabled(it) }
            )

            Divider()

            // System Instruction
            Text("System Instruction", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            var sysInst by remember(settings.systemInstruction) {
                mutableStateOf(settings.systemInstruction)
            }
            OutlinedTextField(
                value = sysInst,
                onValueChange = {
                    sysInst = it
                    viewModel.updateSystemInstruction(it)
                },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
                placeholder = { Text("e.g., You are a helpful assistant...") }
            )

            Divider()

            // About
            Text("About", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Version", style = MaterialTheme.typography.bodyLarge)
                    Text("2.0.0", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Engine", style = MaterialTheme.typography.bodyLarge)
                    Text("llama.cpp (GGUF)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Selected Model", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        settings.selectedModelId.ifBlank { "None" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SettingsSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    display: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(display, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps
        )
    }
}

@Composable
private fun SettingsToggle(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
