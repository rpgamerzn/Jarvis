package com.jarvis.assistant.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * Tiny, safe arithmetic evaluator. No scripting engines, no eval().
 * Grammar:
 *   expression := term (("+" | "-") term)*
 *   term       := power (("*" | "/" | "%") power)*
 *   power      := unary ("^" power)?
 *   unary      := ("+" | "-") unary | primary
 *   primary    := NUMBER | "(" expression ")"
 */
object MathEval {

    fun evaluate(expression: String): Double? {
        val tokens = tokenize(expression) ?: return null
        if (tokens.isEmpty()) return null
        val parser = Parser(tokens)
        val value = parser.expression() ?: return null
        if (!parser.atEnd()) return null
        return value.takeIf { it.isFinite() }
    }

    fun format(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "not a number"
        if (abs(value) < 1e15 && value == floor(value)) {
            return value.toLong().toString()
        }
        return String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
    }

    private fun tokenize(input: String): List<String>? {
        val out = ArrayList<String>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c.isWhitespace() || c == ',' -> i++
                c.isDigit() || c == '.' -> {
                    val start = i
                    var dots = 0
                    while (i < input.length && (input[i].isDigit() || input[i] == '.')) {
                        if (input[i] == '.') dots++
                        i++
                    }
                    if (dots > 1) return null
                    val number = input.substring(start, i)
                    if (number == ".") return null
                    out.add(number)
                }
                c in "+-*/%^()" -> {
                    out.add(c.toString())
                    i++
                }
                else -> return null
            }
        }
        return out
    }

    private class Parser(private val tokens: List<String>) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= tokens.size

        fun expression(): Double? {
            var value = term() ?: return null
            while (pos < tokens.size && (tokens[pos] == "+" || tokens[pos] == "-")) {
                val op = tokens[pos++]
                val rhs = term() ?: return null
                value = if (op == "+") value + rhs else value - rhs
            }
            return value
        }

        private fun term(): Double? {
            var value = power() ?: return null
            while (pos < tokens.size && tokens[pos] in listOf("*", "/", "%")) {
                val op = tokens[pos++]
                val rhs = power() ?: return null
                value = when (op) {
                    "*" -> value * rhs
                    "/" -> {
                        if (rhs == 0.0) return null
                        value / rhs
                    }
                    else -> {
                        if (rhs == 0.0) return null
                        value % rhs
                    }
                }
            }
            return value
        }

        private fun power(): Double? {
            val base = unary() ?: return null
            if (pos < tokens.size && tokens[pos] == "^") {
                pos++
                val exponent = power() ?: return null
                return Math.pow(base, exponent).takeIf { it.isFinite() }
            }
            return base
        }

        private fun unary(): Double? {
            if (pos < tokens.size && (tokens[pos] == "+" || tokens[pos] == "-")) {
                val op = tokens[pos++]
                val value = unary() ?: return null
                return if (op == "-") -value else value
            }
            return primary()
        }

        private fun primary(): Double? {
            if (pos >= tokens.size) return null
            val token = tokens[pos]
            if (token == "(") {
                pos++
                val value = expression() ?: return null
                if (pos >= tokens.size || tokens[pos] != ")") return null
                pos++
                return value
            }
            val number = token.toDoubleOrNull() ?: return null
            pos++
            return number
        }
    }
}
