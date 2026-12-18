package com.localslm.data

import org.junit.Assert.*
import org.junit.Test

class OfflineInferenceTest {
    @Test fun rulesHandleExplicitCommandsOnly() {
        assertNull(OfflineRules.answer("What is 2+2?"))
        assertNull(OfflineRules.answer("/calculator 2+2"))
        assertNotNull(OfflineRules.answer("/help"))
        assertEquals("60", OfflineRules.answer("/calc (12 + 3) * 4"))
        assertEquals("-1.5", OfflineRules.answer("/CALC -3 / 2"))
        assertEquals("2000 m", OfflineRules.answer("/convert 2 km to m"))
        assertEquals("1.5 h", OfflineRules.answer("/convert 90 min to h"))
    }
    @Test fun rulesRejectCodeUnboundedExpressionsAndInvalidUnits() {
        assertTrue(OfflineRules.answer("/calc Runtime.exec('x')")!!.startsWith("Use /calc"))
        assertTrue(OfflineRules.answer("/calc " + "(".repeat(50) + "1" + ")".repeat(50))!!.startsWith("Use /calc"))
        assertTrue(OfflineRules.answer("/calc " + "1+".repeat(200) + "1")!!.startsWith("Use /calc"))
        assertTrue(OfflineRules.answer("/calc 1/0")!!.contains("undefined"))
        assertTrue(OfflineRules.answer("/convert 2 kg to m")!!.contains("different dimensions"))
        assertTrue(OfflineRules.answer("/convert 2 months to s")!!.startsWith("Use /convert"))
    }
    @Test fun budgetsAlwaysReserveOutputAndRespectMemoryWindow() {
        for (context in listOf(512, 2048, 8192)) for (output in listOf(1, 128, 4096)) {
            val budget = InferencePolicy.budget(AppSettings(contextLength = context, maxTokens = output, memoryWindowSize = 8192))
            assertTrue(budget.promptTokens + budget.outputTokens < context)
            assertTrue(budget.promptTokens >= 1 && budget.outputTokens >= 1)
        }
        assertEquals(64, InferencePolicy.budget(AppSettings(memoryWindowSize = 64)).promptTokens)
    }
    @Test fun responseCacheSeparatesConversationModelPromptAndSettings() {
        val settings = AppSettings(temperature = 0f)
        val base = ResponseCache.key("a", "model", "prompt", settings, 128)
        assertNotEquals(base, ResponseCache.key("b", "model", "prompt", settings, 128))
        assertNotEquals(base, ResponseCache.key("a", "other-model", "prompt", settings, 128))
        assertNotEquals(base, ResponseCache.key("a", "model", "changed", settings, 128))
        assertNotEquals(base, ResponseCache.key("a", "model", "prompt", settings.copy(repeatPenalty = 1.5f), 128))
        assertNotEquals(base, ResponseCache.key("a", "model", "prompt", settings, 64))
        assertNotEquals(ResponseCache.key("a:b", "c", "d", settings, 128), ResponseCache.key("a", "b:c", "d", settings, 128))
    }
    @Test fun responseCacheIsBoundedAndCleared() {
        val cache = ResponseCache(maxEntries = 2, maxBytes = 8)
        cache.put("a", "😀"); cache.put("b", "1234")
        assertEquals("😀", cache.get("a"))
        cache.put("c", "x")
        assertNull(cache.get("b")); assertEquals("😀", cache.get("a"))
        cache.put("oversized", "x".repeat(9)); assertNull(cache.get("oversized"))
        cache.clear(); assertNull(cache.get("a")); assertNull(cache.get("c"))
    }
}
