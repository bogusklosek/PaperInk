package dev.klosek.paperink.core.format

import java.util.IdentityHashMap

/** A place in a file's text, 1-based, as a report shows it. A [length] past the end of the line means "to its end". */
internal class Span(val line: Int, val column: Int, val length: Int)

/** Where a key and its value are in a file. A list item has no key, so there [key] is the item too. */
internal class Located(val key: Span, val value: Span) {
    /** The value, unless it is empty or starts on another line, like a section; then the key. */
    fun valueOrKey(): Span = if (value.length > 0 && value.line == key.line) value else key
}

/** Offsets in the text of a key and its value. */
internal class Entry(val keyStart: Int, val keyEnd: Int, val valueStart: Int, val valueEnd: Int)

/** Where a parser found each key of each map and each item of each list it built, so a failure can point at the line. */
internal class Positions {
    private val entries = IdentityHashMap<Any, HashMap<Any, Entry>>()

    fun record(container: Any, key: Any, entry: Entry) {
        entries.getOrPut(container) { HashMap() }[key] = entry
    }

    /** The entry of the last key of [path], or of the deepest key above it that has one, like a dotted TOML key. */
    fun find(root: Any?, path: List<Any>): Entry? {
        var node = root
        var found: Entry? = null
        for (key in path) {
            val container = node ?: break
            val entry = entries[container]?.get(key)
            if (entry != null) found = entry
            node = when (container) {
                is Map<*, *> -> container[key]
                is List<*> -> (key as? Int)?.let { container.getOrNull(it) }
                else -> null
            }
        }
        return found
    }
}

/** Where the key and value at [path] are in [text], or null when the format records no positions or the path is not there. */
internal fun locate(format: ConfigFormat, text: String, path: List<Any>): Located? =
    try {
        when (format) {
            Yaml -> locateInYaml(text, path)
            Json -> Positions().let { located(text, it.find(root = JsonParser(text, it).parseDocument(), path = path)) }
            Toml -> Positions().let { located(text, it.find(root = TomlParser(text, it).parseDocument(), path = path)) }
            else -> null
        }
    } catch (e: RuntimeException) {
        // Only a report asks, and a report without the line beats hiding the error it is about.
        null
    }

private fun located(text: String, entry: Entry?): Located? =
    entry?.let {
        Located(
            key = spanOf(text = text, start = it.keyStart, end = it.keyEnd),
            value = spanOf(text = text, start = it.valueStart, end = it.valueEnd),
        )
    }

/** The span from [start] to [end] in [text], cut at the end of its line, without trailing whitespace. */
internal fun spanOf(text: String, start: Int, end: Int): Span {
    var line = 1
    for (i in 0 until start) if (text[i] == '\n') line++
    val lineStart = text.lastIndexOf('\n', start - 1) + 1
    val lineEnd = text.indexOf('\n', start).let { if (it < 0) text.length else it }
    var last = minOf(a = end, b = lineEnd)
    while (last > start && text[last - 1].isWhitespace()) last--
    return Span(line = line, column = start - lineStart + 1, length = last - start)
}
