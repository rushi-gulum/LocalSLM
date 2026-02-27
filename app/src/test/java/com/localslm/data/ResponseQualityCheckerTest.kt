package com.localslm.data

import org.junit.Assert.*
import org.junit.Test

class ResponseQualityCheckerTest {

    @Test
    fun `normal response returns high score`() {
        val report = ResponseQualityChecker.analyze(
            "The capital of France is Paris. It is known for the Eiffel Tower and rich culture.",
            "What is the capital of France?"
        )
        assertTrue(report.score > 0.7f)
        assertFalse(report.hasRepetition)
        assertTrue(report.isCoherent)
    }

    @Test
    fun `repeated sentences detected`() {
        val report = ResponseQualityChecker.analyze(
            "Hello world. Hello world. Hello world. Hello world.",
            "Say hello"
        )
        assertTrue(report.hasRepetition)
        assertNotNull(report.repetitionDetail)
    }

    @Test
    fun `repeated word in a row detected`() {
        val report = ResponseQualityChecker.analyze(
            "the the the the the the the the",
            "Test question"
        )
        assertTrue(report.hasRepetition)
    }

    @Test
    fun `trigram repetition detected`() {
        val report = ResponseQualityChecker.analyze(
            "I am happy I am happy I am happy I am happy I am happy",
            "How are you?"
        )
        assertTrue(report.hasRepetition)
    }

    @Test
    fun `empty response is not coherent`() {
        val report = ResponseQualityChecker.analyze("", "What is AI?")
        assertFalse(report.isCoherent)
        assertEquals("Empty response", report.coherenceDetail)
    }

    @Test
    fun `garbled text has low coherence`() {
        val report = ResponseQualityChecker.analyze(
            "!@#\$%^&*()_+{}|:<>?~`-=[]\\;',./",
            "Explain machine learning"
        )
        assertFalse(report.isCoherent)
        assertNotNull(report.coherenceDetail)
    }

    @Test
    fun `very short response to long question penalized`() {
        val report = ResponseQualityChecker.analyze(
            "Yes",
            "Can you explain in detail how neural networks work, including backpropagation and gradient descent?"
        )
        assertTrue(report.score < 1.0f)
    }

    @Test
    fun `short response to short question is fine`() {
        val report = ResponseQualityChecker.analyze("Yes", "Is it true?")
        assertTrue(report.isCoherent)
    }
}
