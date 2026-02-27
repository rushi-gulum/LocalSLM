package com.localslm.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

object MarkdownRenderer {

    fun render(
        text: String,
        codeBackground: Color,
        codeForeground: Color
    ): AnnotatedString = buildAnnotatedString {
        val lines = text.split('\n')
        var inCodeBlock = false

        for ((lineIdx, line) in lines.withIndex()) {
            val trimmed = line.trimStart()

            if (trimmed.startsWith("```")) {
                inCodeBlock = !inCodeBlock
                if (inCodeBlock) {
                    // Start of code block - skip the opening marker line
                } else {
                    // End of code block - skip the closing marker
                }
            } else if (inCodeBlock) {
                withStyle(SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    background = codeBackground,
                    color = codeForeground
                )) {
                    append(line)
                }
            } else if (trimmed.startsWith("### ")) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp)) {
                    appendInline(trimmed.removePrefix("### "), codeBackground, codeForeground)
                }
            } else if (trimmed.startsWith("## ")) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp)) {
                    appendInline(trimmed.removePrefix("## "), codeBackground, codeForeground)
                }
            } else if (trimmed.startsWith("# ")) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp)) {
                    appendInline(trimmed.removePrefix("# "), codeBackground, codeForeground)
                }
            } else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                append("  \u2022 ")
                appendInline(trimmed.substring(2), codeBackground, codeForeground)
            } else {
                appendInline(line, codeBackground, codeForeground)
            }

            if (lineIdx < lines.size - 1) append('\n')
        }
    }

    private fun AnnotatedString.Builder.appendInline(
        text: String,
        codeBackground: Color,
        codeForeground: Color
    ) {
        var i = 0
        while (i < text.length) {
            when {
                // Bold: **text**
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end != -1) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append(text[i]); i++
                    }
                }
                // Italic: *text* (but not **)
                text[i] == '*' && (i + 1 >= text.length || text[i + 1] != '*') -> {
                    val end = text.indexOf('*', i + 1)
                    if (end != -1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append(text[i]); i++
                    }
                }
                // Inline code: `text`
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end != -1) {
                        withStyle(SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBackground,
                            color = codeForeground
                        )) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append(text[i]); i++
                    }
                }
                else -> {
                    append(text[i]); i++
                }
            }
        }
    }
}
