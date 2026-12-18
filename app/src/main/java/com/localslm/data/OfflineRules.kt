package com.localslm.data

import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale

/** Explicit commands only: ordinary questions always retain their model/system-prompt semantics. */
object OfflineRules {
    private val commands = setOf("/help", "/about", "/calc", "/convert")
    private fun command(input: String): Pair<String, String> {
        val text = input.trim()
        val end = text.indexOfFirst { it.isWhitespace() }.let { if (it < 0) text.length else it }
        return text.substring(0, end).lowercase(Locale.ROOT) to text.substring(end).trim()
    }
    fun recognizes(input: String): Boolean = command(input).first in commands
    fun answer(input: String): String? {
        val (command, arguments) = command(input)
        return when (command) {
            "/help" -> "Offline commands\n\n/help — Show these commands.\n/calc (12 + 3) * 4 — Calculate with numbers, +, -, *, / and parentheses.\n/convert 2 km to m — Convert length, mass or time.\n/about — Learn about LocalSLM.\n\nThese commands work without a model. Other messages use your selected local model."
            "/about" -> "LocalSLM runs inference on this device. Chats and inference caches stay here. Model downloads are optional; you can import a verified GGUF file offline."
            "/calc" -> try {
                Calculator(arguments).calculate()
            } catch (_: IllegalArgumentException) {
                "Use /calc with numbers, +, -, *, / and parentheses (up to 256 characters). Division by zero is not allowed."
            } catch (_: ArithmeticException) {
                "The calculation is undefined or outside the supported numeric range."
            }
            "/convert" -> convert(arguments)
            else -> null
        }
    }

    private data class UnitValue(val dimension: String, val scale: BigDecimal)
    private val units = mapOf(
        "mm" to UnitValue("length", BigDecimal("0.001")),
        "cm" to UnitValue("length", BigDecimal("0.01")),
        "m" to UnitValue("length", BigDecimal.ONE),
        "km" to UnitValue("length", BigDecimal("1000")),
        "mg" to UnitValue("mass", BigDecimal("0.001")),
        "g" to UnitValue("mass", BigDecimal.ONE),
        "kg" to UnitValue("mass", BigDecimal("1000")),
        "s" to UnitValue("time", BigDecimal.ONE),
        "min" to UnitValue("time", BigDecimal("60")),
        "h" to UnitValue("time", BigDecimal("3600"))
    )
    private val conversion = Regex("([+-]?(?:\\d{1,30}(?:\\.\\d{1,30})?|\\.\\d{1,30}))\\s+([a-z]+)\\s+to\\s+([a-z]+)")
    private fun convert(input: String): String {
        val usage = "Use /convert 2 km to m. Supported units: mm, cm, m, km; mg, g, kg; s, min, h."
        if (input.length > 128) return usage
        val match = conversion.matchEntire(input.lowercase(Locale.ROOT).trim()) ?: return usage
        val from = units[match.groupValues[2]] ?: return usage
        val to = units[match.groupValues[3]] ?: return usage
        if (from.dimension != to.dimension) return "Cannot convert between different dimensions."
        val value = BigDecimal(match.groupValues[1]).multiply(from.scale, MathContext.DECIMAL64)
            .divide(to.scale, MathContext.DECIMAL64)
        return "${decimal(value)} ${match.groupValues[3]}"
    }

    private fun decimal(value: BigDecimal): String = value.stripTrailingZeros().toPlainString()

    private class Calculator(private val text: String) {
        private var position = 0
        private var operations = 0
        fun calculate(): String {
            require(text.isNotBlank() && text.length <= 256)
            val result = expression(0)
            spaces()
            require(position == text.length)
            return decimal(result)
        }
        private fun spaces() { while (position < text.length && text[position].isWhitespace()) position++ }
        private fun take(char: Char): Boolean {
            spaces()
            return if (position < text.length && text[position] == char) { position++; true } else false
        }
        private fun operation() { require(++operations <= 64) }
        private fun expression(depth: Int): BigDecimal {
            var result = term(depth)
            while (true) {
                result = when {
                    take('+') -> { operation(); result.add(term(depth), MathContext.DECIMAL64) }
                    take('-') -> { operation(); result.subtract(term(depth), MathContext.DECIMAL64) }
                    else -> return result
                }
            }
        }
        private fun term(depth: Int): BigDecimal {
            var result = factor(depth)
            while (true) {
                result = when {
                    take('*') -> { operation(); result.multiply(factor(depth), MathContext.DECIMAL64) }
                    take('/') -> { operation(); result.divide(factor(depth), MathContext.DECIMAL64) }
                    else -> return result
                }
            }
        }
        private fun factor(depth: Int): BigDecimal {
            require(depth < 16)
            if (take('+')) return factor(depth + 1)
            if (take('-')) return factor(depth + 1).negate()
            if (take('(')) {
                val value = expression(depth + 1)
                require(take(')'))
                return value
            }
            spaces()
            val start = position
            while (position < text.length && (text[position] in '0'..'9' || text[position] == '.')) position++
            require(position > start && position - start <= 32)
            return text.substring(start, position).toBigDecimal(MathContext.DECIMAL64)
        }
    }
}
