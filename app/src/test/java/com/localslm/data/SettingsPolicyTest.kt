package com.localslm.data

import org.junit.Assert.*
import org.junit.Test

class SettingsPolicyTest {
    @Test fun everyContextAndOutputCombinationKeepsAUsableInputBudget() {
        for (context in listOf(-1, 512, 768, 2048, 8192, Int.MAX_VALUE)) {
            for (output in listOf(-1, 1, 128, 4096, Int.MAX_VALUE)) {
                val settings = SettingsPolicy.normalize(AppSettings(contextLength = context, maxTokens = output, memoryWindowSize = Int.MAX_VALUE))
                val budget = InferencePolicy.budget(settings)
                assertTrue(settings.contextLength in 512..8192)
                assertEquals(0, settings.contextLength % 512)
                assertTrue(budget.promptTokens >= 64)
                assertTrue(budget.outputTokens >= 1)
                assertTrue(budget.promptTokens + budget.outputTokens < settings.contextLength)
                assertEquals(settings.memoryWindowSize, budget.promptTokens)
                assertEquals(settings.maxTokens, budget.outputTokens)
            }
        }
    }
    @Test fun samplingRejectsNonFiniteValuesAndHasTheSameBoundsAsTheEngine() {
        val normalized = SettingsPolicy.normalize(AppSettings(temperature = Float.NaN, topP = Float.NEGATIVE_INFINITY, repeatPenalty = Float.POSITIVE_INFINITY))
        assertEquals(0.7f, normalized.temperature)
        assertEquals(0.9f, normalized.topP)
        assertEquals(1.1f, normalized.repeatPenalty)
        val limits = SettingsPolicy.normalize(AppSettings(temperature = -1f, topP = 0f, repeatPenalty = 9f, inferenceTimeoutSeconds = 999))
        assertEquals(0f, limits.temperature); assertEquals(0.01f, limits.topP)
        assertEquals(2f, limits.repeatPenalty); assertEquals(180, limits.inferenceTimeoutSeconds)
    }
    @Test fun textLimitDoesNotSplitAnEmojiSurrogatePair() {
        val text = "x".repeat(1999) + "😀"
        val normalized = SettingsPolicy.normalize(AppSettings(systemInstruction = text))
        assertEquals("x".repeat(1999), normalized.systemInstruction)
        assertEquals("नमस्ते 😀", SettingsPolicy.systemText("नमस्ते 😀"))
    }
    @Test fun commandsHandleWhitespaceAndNeverTreatOrdinaryQuestionsAsCommands() {
        assertEquals("60", OfflineRules.answer(" /CALC\t(12 + 3) * 4 "))
        assertEquals("2000 m", OfflineRules.answer("/convert\n2 km to m"))
        assertTrue(OfflineRules.recognizes("/help\n"))
        assertNotNull(OfflineRules.answer("/about"))
        assertFalse(OfflineRules.recognizes("Explain /calc 1+1"))
        assertFalse(OfflineRules.recognizes("/calculator 1+1"))
    }
}
