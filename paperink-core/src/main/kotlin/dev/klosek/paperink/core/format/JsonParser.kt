package dev.klosek.paperink.core.format

import dev.klosek.paperink.core.serialization.SerializationException

// Nesting this deep is far beyond any config; the limit keeps hostile input from overflowing the stack.
internal const val MAX_DEPTH = 100

/** Parses JSON; [positions], when given, records where each key and item is, for a report. */
internal class JsonParser(private val text: String, private val positions: Positions? = null) {
    private var pos = 0

    fun parseDocument(): Any? {
        val value = value(depth = 0)
        skipWhitespace()
        if (pos < text.length) fail("unexpected '${text[pos]}'")
        return value
    }

    private fun value(depth: Int): Any? {
        if (depth > MAX_DEPTH) fail("nested deeper than $MAX_DEPTH")
        skipWhitespace()
        if (pos >= text.length) fail("unexpected end of input")
        return when (val c = text[pos]) {
            '{' -> obj(depth)
            '[' -> array(depth)
            '"' -> string()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            else -> if (c == '-' || c in '0'..'9') number() else fail("unexpected '$c'")
        }
    }

    private fun obj(depth: Int): Map<String, Any?> {
        pos++
        val result = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (consume('}')) return result
        var valueEnd: Int
        do {
            skipWhitespace()
            if (pos >= text.length || text[pos] != '"') fail("expected a string key")
            val keyStart = pos
            val key = string()
            val keyEnd = pos
            skipWhitespace()
            expect(':')
            skipWhitespace()
            val valueStart = pos
            result[key] = value(depth + 1)
            valueEnd = pos
            positions?.record(container = result, key = key, entry = Entry(keyStart = keyStart, keyEnd = keyEnd, valueStart = valueStart, valueEnd = valueEnd))
            skipWhitespace()
        } while (consume(','))
        // A key right after a value is the usual slip in a hand-edited file: a comma left out.
        if (pos < text.length && text[pos] == '"') {
            fail(message = "missing comma", at = valueEnd, label = "a comma goes here", help = "end the line with a comma")
        }
        expect('}')
        return result
    }

    private fun array(depth: Int): List<Any?> {
        pos++
        val result = ArrayList<Any?>()
        skipWhitespace()
        if (consume(']')) return result
        do {
            skipWhitespace()
            val start = pos
            result.add(value(depth + 1))
            positions?.record(container = result, key = result.lastIndex, entry = Entry(keyStart = start, keyEnd = pos, valueStart = start, valueEnd = pos))
            skipWhitespace()
        } while (consume(','))
        expect(']')
        return result
    }

    private fun string(): String {
        pos++
        val result = StringBuilder()
        while (true) {
            if (pos >= text.length) fail("unterminated string")
            val c = text[pos++]
            when {
                c == '"' -> return result.toString()
                c == '\\' -> result.append(escape())
                c < ' ' -> fail("control character in string")
                else -> result.append(c)
            }
        }
    }

    private fun escape(): Char {
        if (pos >= text.length) fail("unterminated string")
        return when (val c = text[pos++]) {
            '"', '\\', '/' -> c
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> {
                var code = 0
                repeat(4) {
                    val digit = Character.digit(text.getOrNull(pos++) ?: ' ', 16)
                    if (digit < 0) fail("invalid unicode escape")
                    code = code * 16 + digit
                }
                code.toChar()
            }
            else -> fail("invalid escape '\\$c'")
        }
    }

    private fun number(): Number {
        val start = pos
        while (pos < text.length && text[pos] in "+-.eE0123456789") pos++
        val token = text.substring(start, pos)
        token.toIntOrNull()?.let { return it }
        token.toLongOrNull()?.let { return it }
        token.toBigIntegerOrNull()?.let { return it }
        return token.toDoubleOrNull() ?: fail("invalid number '$token'")
    }

    private fun literal(word: String, value: Boolean?): Boolean? {
        if (!text.startsWith(word, pos)) fail("unexpected '${text[pos]}'")
        pos += word.length
        return value
    }

    private fun consume(c: Char): Boolean {
        if (pos < text.length && text[pos] == c) {
            pos++
            return true
        }
        return false
    }

    private fun expect(c: Char) {
        if (!consume(c)) fail(if (pos < text.length) "expected '$c' but was '${text[pos]}'" else "expected '$c' but the input ended")
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\n\r") pos++
    }

    private fun fail(message: String, at: Int = pos, label: String? = null, help: String? = null): Nothing {
        val span = spanOf(text = text, start = at, end = at)
        throw SerializationException(
            reason = "invalid JSON: $message",
            title = message,
            label = label,
            help = help,
            line = span.line,
            column = span.column,
        )
    }
}
