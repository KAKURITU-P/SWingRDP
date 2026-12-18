// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

/**
 * Small strict JSON parser for the extension declaration and bridge messages.
 *
 * It deliberately rejects duplicate object keys, trailing data, control
 * characters in strings, deep nesting and malformed numbers. The W2IN manifest
 * itself is still parsed by the W2IN runtime; this parser is only for the
 * SWingRDP extension contract.
 */
internal object SWingJson {
    class Invalid(message: String) : Exception(message)

    private const val MAX_DEPTH = 32

    fun parse(text: String): Map<String, Any?> = Parser(text).document()

    private class Parser(private val text: String) {
        private var index = 0
        private var depth = 0

        fun document(): Map<String, Any?> {
            val value = value()
            whitespace()
            if (index != text.length) fail("trailing data")
            @Suppress("UNCHECKED_CAST")
            return value as? Map<String, Any?> ?: fail("root must be an object")
        }

        private fun value(): Any? {
            whitespace()
            if (index >= text.length) fail("unexpected end")
            return when (text[index]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun obj(): Map<String, Any?> {
            enter()
            index++ // {
            val result = linkedMapOf<String, Any?>()
            whitespace()
            if (take('}')) {
                leave()
                return result
            }
            while (true) {
                whitespace()
                if (index >= text.length || text[index] != '"') fail("object key must be a string")
                val key = string()
                if (result.containsKey(key)) fail("duplicate key: $key")
                whitespace()
                if (!take(':')) fail("expected ':'")
                result[key] = value()
                whitespace()
                when {
                    take(',') -> continue
                    take('}') -> break
                    else -> fail("expected ',' or '}'")
                }
            }
            leave()
            return result
        }

        private fun array(): List<Any?> {
            enter()
            index++ // [
            val result = mutableListOf<Any?>()
            whitespace()
            if (take(']')) {
                leave()
                return result
            }
            while (true) {
                result += value()
                whitespace()
                when {
                    take(',') -> continue
                    take(']') -> break
                    else -> fail("expected ',' or ']'")
                }
            }
            leave()
            return result
        }

        private fun string(): String {
            if (!take('"')) fail("expected string")
            val result = StringBuilder()
            while (index < text.length) {
                val value = text[index++]
                when {
                    value == '"' -> return result.toString()
                    value == '\\' -> {
                        if (index >= text.length) fail("unterminated escape")
                        when (val escaped = text[index++]) {
                            '"', '\\', '/' -> result.append(escaped)
                            'b' -> result.append('\b')
                            'f' -> result.append('\u000C')
                            'n' -> result.append('\n')
                            'r' -> result.append('\r')
                            't' -> result.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) fail("short unicode escape")
                                val hex = text.substring(index, index + 4)
                                val code = hex.toIntOrNull(16) ?: fail("invalid unicode escape")
                                result.append(code.toChar())
                                index += 4
                            }
                            else -> fail("invalid escape: $escaped")
                        }
                    }
                    value < ' ' -> fail("control character in string")
                    else -> result.append(value)
                }
            }
            fail("unterminated string")
        }

        private fun number(): Double {
            val start = index
            if (take('-') && index >= text.length) fail("invalid number")
            if (index < text.length && text[index] == '0') {
                index++
            } else {
                if (index >= text.length || text[index] !in '1'..'9') fail("invalid number")
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && text[index] == '.') {
                index++
                if (index >= text.length || !text[index].isDigit()) fail("invalid fraction")
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                if (index >= text.length || !text[index].isDigit()) fail("invalid exponent")
                while (index < text.length && text[index].isDigit()) index++
            }
            return text.substring(start, index).toDoubleOrNull() ?: fail("invalid number")
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, index)) fail("invalid literal")
            index += word.length
            return value
        }

        private fun whitespace() {
            while (index < text.length && text[index] in " \t\r\n") index++
        }

        private fun take(value: Char): Boolean {
            if (index < text.length && text[index] == value) {
                index++
                return true
            }
            return false
        }

        private fun enter() {
            depth++
            if (depth > MAX_DEPTH) fail("nesting too deep")
        }

        private fun leave() {
            depth--
        }

        private fun fail(message: String): Nothing =
            throw Invalid("$message at offset $index")
    }
}
