package com.example.bitnetagent

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * A small, deterministic calculator for standalone arithmetic questions.
 * Unsupported or ambiguous natural-language questions are left to the language model.
 */
object ArithmeticEvaluator {
    private val questionPattern = Regex(
        """(?i)^\s*(?:(?:what\s+is|calculate|compute|solve)\s+)?([0-9\s()+\-*/×÷.]+)\s*\??\s*$"""
    )

    fun answerFor(question: String): String? {
        if (question.length > 128) return null
        val expression = questionPattern.matchEntire(question)?.groupValues?.get(1)?.trim()
            ?: return null
        if (expression.none { it in "+-*/×÷" }) return null

        return try {
            val value = Parser(expression).parse()
            val formatter = DecimalFormat("#,##0.##########", DecimalFormatSymbols(Locale.US)).apply {
                roundingMode = RoundingMode.HALF_UP
            }
            "Calculator: ${formatter.format(value)}"
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    private class Parser(private val input: String) {
        private var position = 0
        private var depth = 0
        private val mathContext = MathContext(12, RoundingMode.HALF_UP)

        fun parse(): BigDecimal {
            val result = expression()
            skipSpaces()
            require(position == input.length) { "Unexpected character" }
            return result.stripTrailingZeros()
        }

        private fun expression(): BigDecimal {
            var value = term()
            while (true) {
                skipSpaces()
                value = when {
                    consume('+') -> value.add(term())
                    consume('-') -> value.subtract(term())
                    else -> return value
                }
            }
        }

        private fun term(): BigDecimal {
            var value = factor()
            while (true) {
                skipSpaces()
                value = when {
                    consume('*') || consume('×') -> value.multiply(factor(), mathContext)
                    consume('/') || consume('÷') -> {
                        val divisor = factor()
                        require(divisor.compareTo(BigDecimal.ZERO) != 0) { "Division by zero" }
                        value.divide(divisor, mathContext)
                    }
                    else -> return value
                }
            }
        }

        private fun factor(): BigDecimal {
            skipSpaces()
            if (consume('+')) return factor()
            if (consume('-')) return factor().negate()
            if (consume('(')) {
                depth++
                require(depth <= 16) { "Expression too deeply nested" }
                val value = expression()
                skipSpaces()
                require(consume(')')) { "Missing closing parenthesis" }
                depth--
                return value
            }
            return number()
        }

        private fun number(): BigDecimal {
            skipSpaces()
            val start = position
            var decimalSeen = false
            while (position < input.length) {
                when {
                    input[position].isDigit() -> position++
                    input[position] == '.' && !decimalSeen -> {
                        decimalSeen = true
                        position++
                    }
                    else -> break
                }
            }
            require(position > start) { "Expected a number" }
            return input.substring(start, position).toBigDecimal()
        }

        private fun consume(char: Char): Boolean {
            if (position < input.length && input[position] == char) {
                position++
                return true
            }
            return false
        }

        private fun skipSpaces() {
            while (position < input.length && input[position].isWhitespace()) position++
        }
    }
}
