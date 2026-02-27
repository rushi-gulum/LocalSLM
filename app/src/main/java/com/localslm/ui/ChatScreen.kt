package com.localslm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    LaunchedEffect(messages.size, uiState.currentResponse) {
        if (messages.isNotEmpty() || uiState.currentResponse.isNotBlank()) {
            listState.animateScrollToItem(
                (messages.size + if (uiState.currentResponse.isNotBlank()) 1 else 0)
                    .coerceAtLeast(0)
            )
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
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, "Conversations")
                        }
                    },
                    title = {
                        Column {
                            Text("LocalSLM", style = MaterialTheme.typography.titleMedium)
                            if (uiState.loadedModelName.isNotBlank()) {
                                Text(
                                    uiState.loadedModelName,
                                    style = MaterialTheme.typography.bodySmall,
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
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        tonalElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "No model loaded",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = onNavigateToModels, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                                Text("Select Model")
                            }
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

                // Messages
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (messages.isEmpty() && uiState.currentResponse.isBlank()) {
                        item {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (uiState.isModelLoaded) "Send a message to start chatting"
                                    else "Load a model to get started",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    items(messages, key = { it.id }) { message ->
                        MessageBubble(
                            message = message,
                            onFeedback = { id, fb -> viewModel.setMessageFeedback(id, fb) },
                            onCopy = { text -> clipboardManager.setText(AnnotatedString(text)) }
                        )
                    }

                    // Streaming response
                    if (uiState.currentResponse.isNotBlank()) {
                        item {
                            MessageBubble(
                                message = ChatMessage(
                                    id = -1,
                                    conversationId = "",
                                    role = "ASSISTANT",
                                    content = uiState.currentResponse,
                                    timestamp = System.currentTimeMillis(),
                                    tokenCount = 0
                                ),
                                onFeedback = null,
                                onCopy = null
                            )
                        }
                    }
                }

                // Input area
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        OutlinedTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Type a message...") },
                            maxLines = 4,
                            enabled = uiState.isModelLoaded && !uiState.isLoadingModel,
                            shape = RoundedCornerShape(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        if (uiState.isGenerating) {
                            FilledIconButton(
                                onClick = { viewModel.stopGeneration() },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(Icons.Default.Stop, "Stop")
                            }
                        } else {
                            FilledIconButton(
                                onClick = {
                                    if (inputText.isNotBlank()) {
                                        viewModel.sendMessage(inputText.trim())
                                        inputText = ""
                                    }
                                },
                                enabled = inputText.isNotBlank() && uiState.isModelLoaded && !uiState.isLoadingModel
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

@Composable
private fun MessageBubble(
    message: ChatMessage,
    onFeedback: ((Long, Int?) -> Unit)?,
    onCopy: ((String) -> Unit)?
) {
    val isUser = message.role == "USER"
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    val codeForeground = MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (isUser) 16.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 16.dp
                    )
                )
                .background(
                    if (isUser) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
                .padding(12.dp)
        ) {
            Column {
                Text(
                    if (isUser) "You" else "Assistant",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))

                // Markdown rendering for assistant messages, plain text for user
                if (!isUser) {
                    Text(
                        text = MarkdownRenderer.render(
                            text = message.content,
                            codeBackground = codeBackground,
                            codeForeground = codeForeground
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }

                // Action buttons (copy + feedback)
                if (message.id > 0) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Feedback buttons for assistant messages only
                        if (!isUser && onFeedback != null) {
                            IconButton(
                                onClick = {
                                    val newFeedback = if (message.feedback == 1) null else 1
                                    onFeedback(message.id, newFeedback)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    if (message.feedback == 1) Icons.Default.ThumbUp
                                    else Icons.Outlined.ThumbUp,
                                    contentDescription = "Thumbs up",
                                    modifier = Modifier.size(14.dp),
                                    tint = if (message.feedback == 1) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            IconButton(
                                onClick = {
                                    val newFeedback = if (message.feedback == -1) null else -1
                                    onFeedback(message.id, newFeedback)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    if (message.feedback == -1) Icons.Default.ThumbDown
                                    else Icons.Outlined.ThumbDown,
                                    contentDescription = "Thumbs down",
                                    modifier = Modifier.size(14.dp),
                                    tint = if (message.feedback == -1) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                        }

                        // Copy button for all persisted messages
                        if (onCopy != null) {
                            IconButton(
                                onClick = { onCopy(message.content) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = "Copy",
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
