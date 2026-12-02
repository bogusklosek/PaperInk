package dev.klosek.paperink.core.format

import dev.klosek.paperink.core.serialization.SerializationException

/** Pretty-printed JSON. Comments are dropped. */
object Json : ConfigFormat {
    override fun parse(text: String): Any? = JsonParser(text).parseDocument()

    override fun write(root: Map<String, Any?>): String = buildString {
        writeValue(root, depth = 0)
        append('\n')
    }
}

private fun StringBuilder.writeValue(value: Any?, depth: Int) {
    when (value) {
        null -> append("null")
        is String -> appendQuoted(value)
        is Boolean -> append(value)
        is Number -> appendNumber(value)
        is Map<*, *> -> writeContainer(open = '{', close = '}', items = value.entries, depth = depth) { entry ->
            appendQuoted(entry.key.toString()).append(": ")
            writeValue(entry.value, depth + 1)
        }
        is List<*> -> writeContainer(open = '[', close = ']', items = value, depth = depth) { writeValue(it, depth + 1) }
        else -> unsupported(value)
    }
}

private fun <E> StringBuilder.writeContainer(open: Char, close: Char, items: Collection<E>, depth: Int, writeItem: (E) -> Unit) {
    append(open)
    items.forEachIndexed { index, item ->
        if (index > 0) append(',')
        newLine(depth + 1)
        writeItem(item)
    }
    if (items.isNotEmpty()) newLine(depth)
    append(close)
}

private fun StringBuilder.newLine(depth: Int) {
    append('\n')
    repeat(depth * 2) { append(' ') }
}

private fun StringBuilder.appendNumber(value: Number) {
    val text = value.toString()
    if (text == "NaN" || text.endsWith("Infinity")) throw SerializationException("JSON cannot hold $text")
    append(text)
}
