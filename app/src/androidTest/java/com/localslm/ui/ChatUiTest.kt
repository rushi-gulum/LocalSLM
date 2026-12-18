package com.localslm.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.localslm.data.*
import com.localslm.ui.theme.LocalSLMTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun everyAssistantReplyHasAnAccessibleTopRightCopyButtonWithoutFeedback() {
        val text = "**Offline reply**\nनमस्ते 😀\n    code"
        var copied: String? = null
        compose.setContent { LocalSLMTheme { Box(Modifier.width(320.dp)) {
            MessageBubble(ChatMessage(id = 42, conversationId = "test", role = "ASSISTANT", content = text,
                timestamp = 0, tokenCount = 4)) { copied = it }
        } } }
        val bubble = compose.onNodeWithTag("assistant-message").fetchSemanticsNode().boundsInRoot
        val copy = compose.onNodeWithTag("copy-reply").fetchSemanticsNode().boundsInRoot
        assertTrue(copy.top < bubble.top + copy.height)
        assertTrue(bubble.right - copy.right >= 0 && bubble.right - copy.right < copy.width / 2)
        compose.onAllNodes(hasContentDescription("Thumbs up") or hasContentDescription("Thumbs down")).assertCountEquals(0)
        compose.onNodeWithContentDescription("Copy reply").performClick()
        compose.runOnIdle { assertEquals(text, copied) }
    }
    @Test fun streamingReplyAlsoSupportsCopy() {
        var copied = ""
        compose.setContent { LocalSLMTheme {
            MessageBubble(ChatMessage(id = -1, conversationId = "test", role = "ASSISTANT", content = "Partial reply",
                timestamp = 0, tokenCount = 2)) { copied = it }
        } }
        compose.onNodeWithContentDescription("Copy reply").performClick()
        compose.runOnIdle { assertEquals("Partial reply", copied) }
    }
    @Test fun settingsControlsPersistAndShowTheirActualDependencies() = runBlocking<Unit> {
        val store = SettingsDataStore(ApplicationProvider.getApplicationContext<Context>())
        val original = store.settings.first()
        val viewModels = ViewModelStore()
        lateinit var view: SettingsViewModel
        try {
            store.updateMemoryEnabled(true); store.updateTemperature(0.7f); store.updateStreamingEnabled(true)
            compose.runOnUiThread { view = SettingsViewModel(store); viewModels.put("settings", view) }
            compose.setContent { LocalSLMTheme { SettingsScreen(view) {} } }
            compose.onNodeWithTag("setting-streaming").performScrollTo().performClick()
            withTimeout(5000) { store.settings.first { !it.streamingEnabled } }
            compose.onNodeWithTag("setting-memory").performScrollTo().performClick()
            withTimeout(5000) { store.settings.first { !it.memoryEnabled } }
            compose.onNodeWithTag("advanced-settings").performScrollTo().performClick()
            compose.onNodeWithTag("setting-kv-cache").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("setting-answer-cache").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("setting-temperature").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
            withTimeout(5000) { store.settings.first { it.temperature == 0f } }
            compose.onNodeWithTag("setting-answer-cache").performScrollTo().assertIsEnabled()
            compose.onNodeWithTag("setting-top-p").performScrollTo().assertIsNotEnabled()
        } finally {
            compose.runOnUiThread { viewModels.clear() }
            store.updateStreamingEnabled(original.streamingEnabled)
            store.updateMemoryEnabled(original.memoryEnabled); store.updateTemperature(original.temperature)
        }
    }
}
