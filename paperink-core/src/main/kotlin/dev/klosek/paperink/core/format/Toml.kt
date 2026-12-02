package dev.klosek.paperink.core.format

import dev.klosek.paperink.core.serialization.Section
import dev.klosek.paperink.core.serialization.SerializationException
import java.math.BigInteger

/**
 * TOML 1.0 with comments. A null value is left out, so a nullable property with a non-null default
 * reads back as the default. A null inside a list, and an integer beyond 64 bits, cannot be written.
 */
object Toml : ConfigFormat {
    override fun parse(text: String): Any? = TomlParser(text).parseDocument()

    override fun write(root: Map<String, Any?>): String = buildString {
        (root as? Section)?.header?.let {
            appendComment(it)
            append('\n')
        }
        writeTable(root, emptyList())
    }
}

// TOML wants the plain pairs of a table first; its sub-tables and arrays of tables follow.
private fun StringBuilder.writeTable(table: Map<*, *>, path: List<String>) {
    val comments = (table as? Section)?.comments.orEmpty()
    for ((key, value) in table) {
        if (value == null || value is Map<*, *> || isTableArray(value)) continue
        comments[key.toString()]?.let { appendComment(it) }
        appendKey(key.toString())
        append(" = ")
        appendInline(value)
        append('\n')
    }
    for ((key, value) in table) {
        val subPath = path + key.toString()
        val comment = comments[key.toString()]
        if (value is Map<*, *>) {
            writeSection(value, subPath, isArrayItem = false, comment = comment)
        } else if (isTableArray(value)) {
            (value as List<*>).forEachIndexed { index, item ->
                writeSection(item as Map<*, *>, subPath, isArrayItem = true, comment = comment.takeIf { index == 0 })
            }
        }
    }
}

private fun StringBuilder.writeSection(table: Map<*, *>, path: List<String>, isArrayItem: Boolean, comment: String?) {
    if (isNotEmpty() && !endsWith("\n\n")) append('\n')
    comment?.let { appendComment(it) }
    append(if (isArrayItem) "[[" else "[")
    path.forEachIndexed { index, key ->
        if (index > 0) append('.')
        appendKey(key)
    }
    append(if (isArrayItem) "]]\n" else "]\n")
    (table as? Section)?.header?.let { appendComment(it) }
    writeTable(table, path)
}

// A list of tables becomes [[sections]]; any other list, even one holding tables, is written inline.
private fun isTableArray(value: Any?): Boolean = value is List<*> && value.isNotEmpty() && value.all { it is Map<*, *> }

private fun StringBuilder.appendInline(value: Any?) {
    when (value) {
        is String -> appendQuoted(value)
        is Boolean -> append(value)
        is Number -> appendNumber(value)
        is Map<*, *> -> {
            val entries = value.entries.filter { it.value != null }
            append(if (entries.isEmpty()) "{}" else "{ ")
            entries.forEachIndexed { index, entry ->
                if (index > 0) append(", ")
                appendKey(entry.key.toString())
                append(" = ")
                appendInline(entry.value)
            }
            if (entries.isNotEmpty()) append(" }")
        }
        is List<*> -> {
            append('[')
            value.forEachIndexed { index, item ->
                if (index > 0) append(", ")
                appendInline(item)
            }
            append(']')
        }
        null -> throw SerializationException("TOML has no null, so a list cannot hold one")
        else -> unsupported(value)
    }
}

private fun StringBuilder.appendNumber(value: Number) {
    if (value is BigInteger && value.bitLength() > 63) throw SerializationException("TOML integers are 64-bit, but got $value")
    when (val text = value.toString()) {
        "NaN" -> append("nan")
        "Infinity" -> append("inf")
        "-Infinity" -> append("-inf")
        else -> append(text)
    }
}

private fun StringBuilder.appendKey(key: String) {
    val isBare = key.isNotEmpty() && key.all(::isBareKeyChar)
    if (isBare) append(key) else appendQuoted(key)
}

private fun StringBuilder.appendComment(text: String) {
    for (line in text.lineSequence()) {
        append('#')
        if (line.isNotEmpty()) append(' ').append(line)
        append('\n')
    }
}
