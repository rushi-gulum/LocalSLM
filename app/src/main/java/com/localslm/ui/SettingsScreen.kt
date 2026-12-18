package com.localslm.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localslm.data.InferencePolicy
import com.localslm.data.SettingsPolicy
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onNavigateBack: () -> Unit) {
    val stored by viewModel.settings.collectAsState()
    val error by viewModel.error.collectAsState()
    val settings = SettingsPolicy.normalize(stored)
    val budget = InferencePolicy.budget(settings)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var leaving by remember { mutableStateOf(false) }
    val back: () -> Unit = {
        if (!leaving) {
            leaving = true
            scope.launch { viewModel.awaitPendingChanges(); onNavigateBack() }
        }
    }
    BackHandler(onBack = back)
    LaunchedEffect(error) { error?.let { snackbar.showSnackbar(it); viewModel.clearError() } }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var instruction by rememberSaveable { mutableStateOf(settings.systemInstruction) }
    var instructionFocused by remember { mutableStateOf(false) }
    LaunchedEffect(settings.systemInstruction, instructionFocused) {
        if (!instructionFocused) instruction = settings.systemInstruction
    }
    Scaffold(modifier = Modifier.imePadding(), snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        TopAppBar(title = { Text("Settings", fontWeight = FontWeight.SemiBold) }, navigationIcon = {
            IconButton(onClick = back) { Icon(Icons.Default.ArrowBack, "Back") }
        })
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Text("Make replies work for you.", style = MaterialTheme.typography.headlineSmall)
                Text("Changes apply to your next reply. Everything runs on this device.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

                SettingsSection("Conversation") {
                    SettingsToggle("Streaming replies", "Show the reply as it is generated.", settings.streamingEnabled,
                        viewModel::updateStreamingEnabled, tag = "setting-streaming")
                    Divider()
                    SettingsToggle("Chat memory", "Include earlier messages in this conversation.", settings.memoryEnabled,
                        viewModel::updateMemoryEnabled, tag = "setting-memory")
                }
                SettingsSection("Response limits") {
                    SettingsSlider("Reply length", "Maximum generated tokens; a token is usually part of a word.",
                        settings.maxTokens.toFloat(), 1f..SettingsPolicy.outputLimit(settings.contextLength).toFloat(),
                        "${budget.outputTokens} tokens", { viewModel.updateMaxTokens(it.roundToInt()) }, tag = "setting-output")
                    SettingsSlider("Time limit", "Stop a reply that takes too long.", settings.inferenceTimeoutSeconds.toFloat(),
                        5f..180f, "${settings.inferenceTimeoutSeconds} seconds", { viewModel.updateInferenceTimeout(it.roundToInt()) },
                        steps = 34, tag = "setting-timeout")
                }
                SettingsSection("System instruction", "An optional instruction used for model replies.") {
                    OutlinedTextField(value = instruction, onValueChange = {
                        instruction = SettingsPolicy.systemText(it)
                        viewModel.updateSystemInstruction(instruction)
                    }, modifier = Modifier.fillMaxWidth().onFocusChanged { instructionFocused = it.isFocused }
                        .testTag("setting-system"), minLines = 3, maxLines = 7,
                        placeholder = { Text("For example: Answer in simple English.") },
                        supportingText = { Text("${instruction.length} / ${SettingsPolicy.SYSTEM_INSTRUCTION_LIMIT}") },
                        shape = RoundedCornerShape(16.dp))
                }
                SettingsSection("Offline commands") {
                    SettingsToggle("Enable commands", "Calculate and convert without loading a model.", settings.rulesEnabled,
                        viewModel::updateRulesEnabled, tag = "setting-rules")
                    Text((if (settings.rulesEnabled) "Try these in chat:" else "Enable commands to use these shortcuts:") + "\n\n/help\n/calc (12 + 3) * 4\n/convert 2 km to m\n/about",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { advanced = !advanced }
                            .testTag("advanced-settings").padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Advanced inference", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Sampling, context and memory reuse", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(if (advanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                if (advanced) "Hide advanced settings" else "Show advanced settings")
                        }
                        if (advanced) Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            SettingsSlider("Temperature", "0 selects the highest-scoring tokens and enables answer caching.",
                                settings.temperature, 0f..2f, String.format(Locale.US, "%.2f", settings.temperature),
                                viewModel::updateTemperature, steps = 39, tag = "setting-temperature")
                            SettingsSlider("Top-P", if (settings.temperature == 0f) "Used when temperature is above 0."
                                else "Limit the pool of tokens considered for a reply.", settings.topP, 0.01f..1f,
                                String.format(Locale.US, "%.2f", settings.topP), viewModel::updateTopP,
                                enabled = settings.temperature > 0f, tag = "setting-top-p")
                            SettingsSlider("Repeat penalty", "Values above 1 discourage repeated tokens.", settings.repeatPenalty,
                                1f..2f, String.format(Locale.US, "%.2f", settings.repeatPenalty), viewModel::updateRepeatPenalty,
                                steps = 19, tag = "setting-penalty")
                            Divider()
                            SettingsSlider("Context capacity", "Changing this reloads the selected model and stops its current reply.",
                                settings.contextLength.toFloat(), 512f..8192f, "${settings.contextLength} tokens",
                                { viewModel.updateContextLength(it.roundToInt()) }, steps = 14, tag = "setting-context")
                            SettingsSlider("Input budget", "Includes your question, system instruction and remembered messages.",
                                settings.memoryWindowSize.toFloat(), 64f..SettingsPolicy.inputLimit(settings.contextLength, settings.maxTokens).toFloat(),
                                "${budget.promptTokens} tokens", { viewModel.updateMemoryWindowSize(it.roundToInt()) }, tag = "setting-input")
                            Divider()
                            SettingsToggle("Reuse prompt computation", if (settings.memoryEnabled) "Reuse matching conversation tokens held in RAM."
                                else "Enable Chat memory to reuse conversation tokens.", settings.kvCacheEnabled && settings.memoryEnabled,
                                viewModel::updateKvCacheEnabled, enabled = settings.memoryEnabled, tag = "setting-kv-cache")
                            SettingsToggle("Cache completed answers", if (settings.temperature == 0f) "Reuse identical completed requests. The cache stays in RAM."
                                else "Set Temperature to 0 to enable answer caching.", settings.responseCacheEnabled && settings.temperature == 0f,
                                viewModel::updateResponseCacheEnabled, enabled = settings.temperature == 0f, tag = "setting-answer-cache")
                            SettingsToggle("Stop repeated output", "End a reply when a token or phrase loops.", settings.stopRepetition,
                                viewModel::updateStopRepetition, tag = "setting-repetition")
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("LocalSLM ${com.localslm.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelLarge)
                    Text(settings.selectedModelId.ifBlank { "No model selected" }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, description: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            content()
        }
    }
}

@Composable
private fun SettingsSlider(label: String, description: String, value: Float, range: ClosedFloatingPointRange<Float>,
    display: String, onValueChange: (Float) -> Unit, steps: Int = 0, enabled: Boolean = true, tag: String) {
    var draft by remember(value, range.start, range.endInclusive) { mutableStateOf(value.coerceIn(range)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(if (draft == value) display else when {
                label == "Temperature" || label == "Top-P" || label == "Repeat penalty" -> String.format(Locale.US, "%.2f", draft)
                label == "Time limit" -> "${draft.roundToInt()} seconds"
                else -> "${draft.roundToInt()} tokens"
            }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(value = draft, onValueChange = { draft = it }, onValueChangeFinished = { onValueChange(draft) },
            valueRange = range, steps = steps, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag(tag))
    }
}

@Composable
private fun SettingsToggle(label: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true, tag: String) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
        .testTag(tag).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.55f))
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
