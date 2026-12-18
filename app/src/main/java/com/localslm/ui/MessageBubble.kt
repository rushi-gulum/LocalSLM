package com.localslm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localslm.data.ChatMessage
import kotlinx.coroutines.delay

@Composable
internal fun MessageBubble(message: ChatMessage, onCopy: (String) -> Unit) {
    val isUser = message.role == "USER"
    var copied by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1800); copied = false } }
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    val codeForeground = MaterialTheme.colorScheme.onSurface
    val rendered = remember(message.content, codeBackground, codeForeground) {
        MarkdownRenderer.render(message.content, codeBackground, codeForeground)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Surface(
            modifier = Modifier.fillMaxWidth(if (isUser) 0.88f else 1f)
                .testTag(if (isUser) "user-message" else "assistant-message"),
            shape = RoundedCornerShape(22.dp),
            color = if (isUser) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isUser) "You" else "Assistant", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!isUser) {
                        IconButton(onClick = { onCopy(message.content); copied = true },
                            modifier = Modifier.size(48.dp).testTag("copy-reply")) {
                            Icon(if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = if (copied) "Reply copied" else "Copy reply",
                                modifier = Modifier.size(19.dp))
                        }
                    } else Spacer(Modifier.height(32.dp))
                }
                SelectionContainer {
                    if (isUser) Text(message.content, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp, top = 4.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    else Text(rendered, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 22.dp, top = 2.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                        color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
