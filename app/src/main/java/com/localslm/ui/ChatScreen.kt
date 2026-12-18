package com.localslm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localslm.data.ChatMessage
import com.localslm.data.Conversation
import kotlinx.coroutines.launch

enum class ExportFormat { TXT, JSON, PDF }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onNavigateToModels: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onExportChat: (ExportFormat) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val conversations by viewModel.conversations.collectAsState()
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    // Auto-scroll to bottom on new messages
    LaunchedEffect(messages.size, uiState.currentResponse, uiState.isGenerating) {
        if (messages.isNotEmpty() || uiState.isGenerating) {
            val extra = if (uiState.currentResponse.isNotBlank() || uiState.isGenerating) 1 else 0
            listState.animateScrollToItem((messages.size + extra - 1).coerceAtLeast(0))
        }
    }

    // Dismiss error
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ConversationDrawer(
                conversations = conversations,
                activeConversationId = uiState.conversationId,
                onSelectConversation = { convId ->
                    viewModel.switchConversation(convId)
                    scope.launch { drawerState.close() }
                },
                onDeleteConversation = { conversation ->
                    viewModel.deleteConversation(conversation)
                },
                onNewChat = {
                    viewModel.newConversation()
                    scope.launch { drawerState.close() }
                }
            )
        }
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            modifier = Modifier.imePadding(),
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, "Conversations")
                        }
                    },
                    title = {
                        Column {
                            Text("LocalSLM", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            if (uiState.loadedModelName.isNotBlank()) {
                                Text(
                                    uiState.loadedModelName,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.newConversation() }) {
                            Icon(Icons.Default.Add, "New Chat")
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Default.MoreVert, "Menu")
                            }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Models") },
                                    onClick = { showMenu = false; onNavigateToModels() },
                                    leadingIcon = { Icon(Icons.Default.Download, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    onClick = { showMenu = false; onNavigateToSettings() },
                                    leadingIcon = { Icon(Icons.Default.Settings, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Chat") },
                                    onClick = { showMenu = false; showExportDialog = true },
                                    leadingIcon = { Icon(Icons.Default.Share, null) }
                                )
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // Model status bar
                if (!uiState.isModelLoaded && !uiState.isLoadingModel) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "No model loaded",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(onClick = onNavigateToModels, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                                Text("Models")
                            }
                        }
                    }
                    if (settings.selectedModelId.isNotBlank()) {
                        TextButton(onClick = { viewModel.loadSelectedModel() }, modifier = Modifier.align(Alignment.End).padding(end = 20.dp)) {
                            Text("Retry selected model")
                        }
                    }
                }

                if (uiState.isLoadingModel) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        "Loading model...",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (uiState.responseSource.isNotBlank()) {
                    Text(uiState.responseSource, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelSmall)
                }
                // Messages
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (messages.isEmpty() && uiState.currentResponse.isBlank()) {
                        item {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (uiState.isModelLoaded) "Send a message to start chatting"
                                    else if (settings.rulesEnabled) "Use /help for offline commands,\nor choose a model to start chatting."
                                    else "Choose a model to start chatting.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.padding(24.dp)
                                )
                            }
                        }
                    }

                    items(messages, key = { it.id }) { message ->
                      Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                        MessageBubble(
                            message = message,
                            onCopy = { text -> clipboardManager.setText(AnnotatedString(text)) }
                        )
                      }
                    }

                    // Streaming response
                    if (uiState.currentResponse.isNotBlank()) {
                        item {
                          Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                            MessageBubble(
                                message = ChatMessage(
                                    id = -1,
                                    conversationId = "",
                                    role = "ASSISTANT",
                                    content = uiState.currentResponse,
                                    timestamp = System.currentTimeMillis(),
                                    tokenCount = 0
                                ),
                                onCopy = { text -> clipboardManager.setText(AnnotatedString(text)) }
                            )
                          }
                        }
                    }
                    if (uiState.isGenerating && uiState.currentResponse.isBlank()) {
                        item {
                            Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("Generating locally…", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                // Input area
                Surface(tonalElevation = 1.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        OutlinedTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            modifier = Modifier.weight(1f).widthIn(max = 680.dp),
                            label = { Text("Message") },
                            placeholder = { Text("Type a message...") },
                            maxLines = 4,
                            enabled = !uiState.isLoadingModel,
                            shape = RoundedCornerShape(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        if (uiState.isGenerating) {
                            FilledIconButton(
                                onClick = { viewModel.stopGeneration() },
                                modifier = Modifier.size(48.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(Icons.Default.Stop, "Stop")
                            }
                        } else {
                            FilledIconButton(
                                onClick = {
                                    if (inputText.isNotBlank() && viewModel.sendMessage(inputText)) {
                                        inputText = ""
                                    }
                                },
                                enabled = inputText.isNotBlank() && !uiState.isLoadingModel,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.Send, "Send")
                            }
                        }
                    }
                }
            }
        }
    }

    // Export format dialog
    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Export Chat") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose export format:", style = MaterialTheme.typography.bodyMedium)
                    Button(
                        onClick = { showExportDialog = false; onExportChat(ExportFormat.TXT) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Text (.txt)") }
                    Button(
                        onClick = { showExportDialog = false; onExportChat(ExportFormat.JSON) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("JSON (.json)") }
                    Button(
                        onClick = { showExportDialog = false; onExportChat(ExportFormat.PDF) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("PDF (.pdf)") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ConversationDrawer(
    conversations: List<Conversation>,
    activeConversationId: String,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (Conversation) -> Unit,
    onNewChat: () -> Unit
) {
    ModalDrawerSheet(modifier = Modifier.widthIn(max = 300.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Conversations", style = MaterialTheme.typography.titleLarge)
            FilledTonalIconButton(onClick = onNewChat, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Add, "New Chat", modifier = Modifier.size(20.dp))
            }
        }
        Divider()

        if (conversations.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No conversations yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(conversations, key = { it.id }) { conversation ->
                    val isActive = conversation.id == activeConversationId
                    NavigationDrawerItem(
                        label = {
                            Text(
                                conversation.title.ifBlank { "New Chat" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        selected = isActive,
                        onClick = { onSelectConversation(conversation.id) },
                        badge = {
                            IconButton(
                                onClick = { onDeleteConversation(conversation) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }
        }
    }
}
