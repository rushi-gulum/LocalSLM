package com.localslm.data

data class QualityReport(
    val score: Float,
    val hasRepetition: Boolean,
    val repetitionDetail: String?,
    val isCoherent: Boolean,
    val coherenceDetail: String?
)

object ResponseQualityChecker {

    fun analyze(response: String, question: String): QualityReport {
        val repetitionResult = detectRepetition(response)
        val coherenceResult = checkCoherence(response, question)

        var score = 1.0f
        if (repetitionResult.first) score -= 0.3f
        if (!coherenceResult.first) score -= 0.3f
        if (response.length < 20 && question.length > 30) score -= 0.2f

        return QualityReport(
            score = score.coerceIn(0f, 1f),
            hasRepetition = repetitionResult.first,
            repetitionDetail = repetitionResult.second,
            isCoherent = coherenceResult.first,
            coherenceDetail = coherenceResult.second
        )
    }

    private fun detectRepetition(text: String): Pair<Boolean, String?> {
        val sentences = text.split(Regex("[.!?]+")).map { it.trim() }.filter { it.isNotBlank() }
        if (sentences.size >= 2) {
            val consecutiveDups = sentences.zipWithNext().count { (a, b) ->
                a.equals(b, ignoreCase = true)
            }
            if (consecutiveDups >= 2) {
                return true to "Repeated sentences detected ($consecutiveDups consecutive duplicates)"
            }
        }

        val words = text.lowercase().split(Regex("\\s+"))
        if (words.size >= 9) {
            val trigrams = words.windowed(3).map { it.joinToString(" ") }
            val trigramCounts = trigrams.groupingBy { it }.eachCount()
            val maxRepeat = trigramCounts.maxByOrNull { it.value }
            if (maxRepeat != null && maxRepeat.value >= 4) {
                return true to "Phrase '${maxRepeat.key}' repeated ${maxRepeat.value} times"
            }
        }

        if (words.size >= 6) {
            for (i in 0..words.size - 6) {
                val window = words.subList(i, i + 6)
                if (window.distinct().size == 1) {
                    return true to "Word '${window[0]}' repeated 6+ times in a row"
                }
            }
        }

        return false to null
    }

    private fun checkCoherence(response: String, question: String): Pair<Boolean, String?> {
        if (response.isBlank()) {
            return false to "Empty response"
        }

        val alphanumericRatio = response.count { it.isLetterOrDigit() }.toFloat() / response.length
        if (alphanumericRatio < 0.3f && response.length > 10) {
            return false to "Response appears garbled (low alphanumeric ratio: ${(alphanumericRatio * 100).toInt()}%)"
        }

        if (response.length < 5 && question.length > 50) {
            return false to "Very short response for a detailed question"
        }

        return true to null
    }
}
