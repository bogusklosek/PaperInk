package dev.klosek.paperink.core.format

import dev.klosek.paperink.core.serialization.SerializationException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAccessor

private const val END = '\u0000'

// java.time alone would also take a time without seconds or an offset without minutes, which TOML does not allow.
private val DATE_TIME_SHAPE = Regex("""\d{4}-\d{2}-\d{2}(T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|[+-]\d{2}:\d{2})?)?|\d{2}:\d{2}:\d{2}(\.\d+)?""")

// How a table came to exist decides what the rest of the document may still add to it.
private enum class Origin {
    // A parent named by the [header] of a sub-table, which may still get a [header] of its own.
    IMPLICIT,
    HEADER,
    // Dotted keys may keep adding to a table that dotted keys created.
    DOTTED,
    // Written as { ... }, so it is complete.
    INLINE,
}

private class Table(var origin: Origin) : LinkedHashMap<String, Any?>()

// Built by [[headers]]. An array written as a value stays a plain list, which [[headers]] may not extend.
private class TableArray : ArrayList<Table>()

internal fun isBareKeyChar(c: Char): Boolean = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '-'

/**
 * Parses TOML 1.0. Integers become Long. Dates and times stay Strings, like in YAML, so a String field can hold
 * 2024-01-01 and a LocalDate serializer parses it.
 */
internal class TomlParser(private val text: String, private val positions: Positions? = null) {
    private val root = Table(Origin.HEADER)
    private var pos = 0

    fun parseDocument(): Map<String, Any?> {
        var table = root
        while (pos < text.length) {
            skipSpaces()
            when (peek()) {
                '[' -> table = header()
                '#', '\n', '\r', END -> {}
                else -> keyValue(table, depth = 0)
            }
            endOfLine()
        }
        return root
    }

    private fun header(): Table {
        val start = pos
        val isArray = text.startsWith("[[", pos)
        pos += if (isArray) 2 else 1
        val path = key()
        expect(if (isArray) "]]" else "]")
        var parent = root
        for (index in 0 until path.lastIndex) parent = headerChild(parent, path[index])
        val name = path.last()
        val isNew = name !in parent
        val table = if (isArray) appendTable(parent, path) else defineTable(parent, path)
        if (positions != null) {
            val entry = Entry(keyStart = start, keyEnd = pos, valueStart = start, valueEnd = pos)
            if (isNew) positions.record(container = parent, key = name, entry = entry)
            (parent[name] as? TableArray)?.let { positions.record(container = it, key = it.lastIndex, entry = entry) }
        }
        return table
    }

    private fun headerChild(parent: Table, name: String): Table =
        when (val existing = parent[name]) {
            null -> Table(Origin.IMPLICIT).also { parent[name] = it }
            is TableArray -> existing.last()
            is Table -> if (existing.origin == Origin.INLINE) fail("'$name' is an inline table, which cannot be extended") else existing
            else -> fail("'$name' is not a table")
        }

    private fun defineTable(parent: Table, path: List<String>): Table {
        val existing = parent[path.last()] ?: return Table(Origin.HEADER).also { parent[path.last()] = it }
        if (existing !is Table || existing.origin != Origin.IMPLICIT) fail("[${path.joinToString(".")}] is already defined")
        existing.origin = Origin.HEADER
        return existing
    }

    private fun appendTable(parent: Table, path: List<String>): Table {
        val array = when (val existing = parent[path.last()]) {
            null -> TableArray().also { parent[path.last()] = it }
            is TableArray -> existing
            else -> fail("[[${path.joinToString(".")}]] is already defined as something else")
        }
        return Table(Origin.HEADER).also { array.add(it) }
    }

    private fun keyValue(table: Table, depth: Int) {
        skipSpaces()
        val keyStart = pos
        val path = key()
        val keyEnd = pos
        expect("=")
        skipSpaces()
        var parent = table
        for (index in 0 until path.lastIndex) parent = dottedChild(parent, path[index])
        val name = path.last()
        if (name in parent) fail(message = "duplicate key '$name'", at = keyStart, help = "keep one of the two lines")
        val valueStart = pos
        parent[name] = value(depth)
        positions?.record(container = parent, key = name, entry = Entry(keyStart = keyStart, keyEnd = keyEnd, valueStart = valueStart, valueEnd = pos))
    }

    private fun dottedChild(parent: Table, name: String): Table {
        val existing = parent[name] ?: return Table(Origin.DOTTED).also { parent[name] = it }
        if (existing !is Table || existing.origin != Origin.DOTTED) fail("'$name' is already defined")
        return existing
    }

    private fun key(): List<String> {
        val path = ArrayList<String>(2)
        do {
            skipSpaces()
            path.add(simpleKey())
            skipSpaces()
        } while (consume('.'))
        return path
    }

    private fun simpleKey(): String {
        if (peek() == '"' || peek() == '\'') {
            if (text.startsWith("\"\"\"", pos) || text.startsWith("'''", pos)) fail("a key cannot be a multi-line string")
            return string()
        }
        val start = pos
        while (pos < text.length && isBareKeyChar(text[pos])) pos++
        if (pos == start) fail("expected a key")
        return text.substring(start, pos)
    }

    private fun value(depth: Int): Any {
        if (depth > MAX_DEPTH) fail("nested deeper than $MAX_DEPTH")
        return when (peek()) {
            '"', '\'' -> string()
            '[' -> array(depth)
            '{' -> inlineTable(depth)
            else -> scalar()
        }
    }

    private fun array(depth: Int): List<Any> {
        pos++
        val result = ArrayList<Any>()
        skipBlank()
        while (!consume(']')) {
            val start = pos
            result.add(value(depth + 1))
            positions?.record(container = result, key = result.lastIndex, entry = Entry(keyStart = start, keyEnd = pos, valueStart = start, valueEnd = pos))
            skipBlank()
            if (!consume(',')) {
                expect("]")
                break
            }
            skipBlank()
        }
        return result
    }

    private fun inlineTable(depth: Int): Table {
        pos++
        val table = Table(Origin.INLINE)
        skipSpaces()
        if (consume('}')) return table
        do {
            keyValue(table, depth + 1)
            skipSpaces()
        } while (consume(','))
        expect("}")
        return table
    }

    private fun string(): String {
        val quote = text[pos]
        val closing = if (quote == '"') "\"\"\"" else "'''"
        val isMultiLine = text.startsWith(closing, pos)
        pos += if (isMultiLine) 3 else 1
        // A line break right after the opening quotes is not part of the string.
        if (isMultiLine) consumeNewline()
        val result = StringBuilder()
        var runStart = pos
        while (true) {
            val c = peek()
            when {
                pos >= text.length -> fail("unterminated string")
                c == quote && !isMultiLine -> {
                    result.append(text, runStart, pos)
                    pos++
                    return result.toString()
                }
                c == quote && text.startsWith(closing, pos) -> {
                    // One or two quotes may sit right before the closing three.
                    var end = pos + 3
                    while (end - pos < 5 && end < text.length && text[end] == quote) end++
                    result.append(text, runStart, end - 3)
                    pos = end
                    return result.toString()
                }
                c == '\\' && quote == '"' -> {
                    result.append(text, runStart, pos)
                    pos++
                    escape(result, isMultiLine)
                    runStart = pos
                }
                c == '\n' || c == '\r' -> {
                    if (!isMultiLine) fail("unterminated string")
                    if (!consumeNewline()) fail("control character in string")
                }
                c == '\t' -> pos++
                c < ' ' || c == '\u007F' -> fail("control character in string")
                else -> pos++
            }
        }
    }

    private fun escape(result: StringBuilder, isMultiLine: Boolean) {
        if (pos >= text.length) fail("unterminated string")
        val c = text[pos]
        if (isMultiLine && (c == ' ' || c == '\t' || c == '\n' || c == '\r')) {
            trimLineEndingBackslash()
            return
        }
        pos++
        when (c) {
            'b' -> result.append('\b')
            't' -> result.append('\t')
            'n' -> result.append('\n')
            'f' -> result.append('\u000C')
            'r' -> result.append('\r')
            '"', '\\' -> result.append(c)
            'u' -> result.appendCodePoint(unicodeEscape(digits = 4))
            'U' -> result.appendCodePoint(unicodeEscape(digits = 8))
            else -> fail("invalid escape '\\$c'")
        }
    }

    // A backslash that ends a line drops the line break and all whitespace up to the next text.
    private fun trimLineEndingBackslash() {
        skipSpaces()
        if (!consumeNewline()) fail("only whitespace may follow a backslash at the end of a line")
        do {
            skipSpaces()
        } while (consumeNewline())
    }

    private fun unicodeEscape(digits: Int): Int {
        var code = 0
        repeat(digits) {
            val c = peek()
            val digit = if (c.code < 128) Character.digit(c, 16) else -1
            if (digit < 0) fail("invalid unicode escape")
            code = code * 16 + digit
            pos++
        }
        if (!Character.isValidCodePoint(code) || code in Character.MIN_SURROGATE.code..Character.MAX_SURROGATE.code) {
            fail("unicode escape is not a scalar value")
        }
        return code
    }

    private fun scalar(): Any {
        val token = scalarToken()
        return when {
            token.isEmpty() -> fail(if (pos < text.length) "expected a value but was '${text[pos]}'" else "expected a value")
            token == "true" -> true
            token == "false" -> false
            isDateTime(token) -> dateTime(token)
            token == "inf" || token == "+inf" -> Double.POSITIVE_INFINITY
            token == "-inf" -> Double.NEGATIVE_INFINITY
            token == "nan" || token == "+nan" || token == "-nan" -> Double.NaN
            token.startsWith("0x") -> radixInteger(token, radix = 16)
            token.startsWith("0o") -> radixInteger(token, radix = 8)
            token.startsWith("0b") -> radixInteger(token, radix = 2)
            else -> decimal(token)
        }
    }

    private fun scalarToken(): String {
        val start = pos
        skipScalarChars()
        // A date and a time may be separated by a space instead of a T.
        val isDate = pos - start == 10 && text[start + 4] == '-' && text[start + 7] == '-'
        if (isDate && peek() == ' ' && text.getOrNull(pos + 3) == ':') {
            pos++
            skipScalarChars()
        }
        return text.substring(start, pos)
    }

    private fun skipScalarChars() {
        while (pos < text.length) {
            val c = text[pos]
            if (c !in 'a'..'z' && c !in 'A'..'Z' && c !in '0'..'9' && c !in "_+-.:") return
            pos++
        }
    }

    // Numbers never hold a colon or two dashes at these places, so this cannot mistake one for a date.
    private fun isDateTime(token: String): Boolean = token.length >= 8 && (token[2] == ':' || (token[4] == '-' && token[7] == '-'))

    private fun dateTime(token: String): String {
        val iso = token.replace(' ', 'T').replace('t', 'T').replace('z', 'Z')
        if (!DATE_TIME_SHAPE.matches(iso)) fail("invalid date or time '$token'")
        val hasOffset = iso.endsWith('Z') || iso.indexOf('+', 10) >= 0 || iso.indexOf('-', 10) >= 0
        val parsed: TemporalAccessor = try {
            when {
                iso[2] == ':' -> LocalTime.parse(iso)
                iso.length == 10 -> LocalDate.parse(iso)
                hasOffset -> OffsetDateTime.parse(iso)
                else -> LocalDateTime.parse(iso)
            }
        } catch (_: DateTimeParseException) {
            fail("invalid date or time '$token'")
        }
        return parsed.toString()
    }

    private fun radixInteger(token: String, radix: Int): Long {
        if (digitsEnd(token = token, start = 2, radix = radix) != token.length) fail("invalid number '$token'")
        return token.substring(2).replace("_", "").toLongOrNull(radix) ?: fail("'$token' does not fit in 64 bits")
    }

    private fun decimal(token: String): Any {
        val integerStart = if (token[0] == '+' || token[0] == '-') 1 else 0
        var end = digitsEnd(token = token, start = integerStart, radix = 10)
        if (token[integerStart] == '0' && end > integerStart + 1) fail("leading zero in '$token'")
        var isFloat = false
        if (end < token.length && token[end] == '.') {
            end = digitsEnd(token = token, start = end + 1, radix = 10)
            isFloat = true
        }
        if (end < token.length && (token[end] == 'e' || token[end] == 'E')) {
            end++
            if (end < token.length && (token[end] == '+' || token[end] == '-')) end++
            end = digitsEnd(token = token, start = end, radix = 10)
            isFloat = true
        }
        if (end != token.length) fail("invalid number '$token'")
        val digits = token.replace("_", "")
        return if (isFloat) digits.toDouble() else digits.toLongOrNull() ?: fail("'$token' does not fit in 64 bits")
    }

    // The end of a run of digits in which every underscore sits between two digits.
    private fun digitsEnd(token: String, start: Int, radix: Int): Int {
        fun isDigit(index: Int): Boolean = index < token.length && Character.digit(token[index], radix) >= 0
        if (!isDigit(start)) fail("invalid number '$token'")
        var end = start + 1
        while (true) {
            end = when {
                isDigit(end) -> end + 1
                end < token.length && token[end] == '_' && isDigit(end + 1) -> end + 2
                else -> return end
            }
        }
    }

    private fun endOfLine() {
        skipSpaces()
        if (peek() == '#') skipComment()
        if (pos < text.length && !consumeNewline()) fail("expected the end of the line but was '${text[pos]}'")
    }

    // Arrays may span lines and hold comments.
    private fun skipBlank() {
        do {
            skipSpaces()
            if (peek() == '#') skipComment()
        } while (consumeNewline())
    }

    private fun skipComment() {
        while (pos < text.length && text[pos] != '\n' && text[pos] != '\r') {
            val c = text[pos]
            if (c < ' ' && c != '\t' || c == '\u007F') fail("control character in comment")
            pos++
        }
    }

    private fun skipSpaces() {
        while (pos < text.length && (text[pos] == ' ' || text[pos] == '\t')) pos++
    }

    private fun consumeNewline(): Boolean {
        if (peek() == '\n') {
            pos++
            return true
        }
        if (text.startsWith("\r\n", pos)) {
            pos += 2
            return true
        }
        return false
    }

    private fun consume(c: Char): Boolean {
        if (peek() != c) return false
        pos++
        return true
    }

    private fun expect(token: String) {
        if (!text.startsWith(token, pos)) fail(if (pos < text.length) "expected '$token' but was '${text[pos]}'" else "expected '$token' but the input ended")
        pos += token.length
    }

    private fun peek(): Char = if (pos < text.length) text[pos] else END

    private fun fail(message: String, at: Int = pos, help: String? = null): Nothing {
        val span = spanOf(text = text, start = at, end = at)
        throw SerializationException(
            reason = "invalid TOML: $message",
            title = message,
            help = help,
            line = span.line,
            column = span.column,
        )
    }
}
