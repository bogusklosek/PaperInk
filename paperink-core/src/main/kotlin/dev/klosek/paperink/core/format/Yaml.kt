package dev.klosek.paperink.core.format

import dev.klosek.paperink.core.serialization.Section
import dev.klosek.paperink.core.serialization.SerializationException
import org.yaml.snakeyaml.error.MarkedYAMLException
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.nodes.MappingNode
import org.yaml.snakeyaml.nodes.Node
import org.yaml.snakeyaml.nodes.ScalarNode
import org.yaml.snakeyaml.nodes.SequenceNode

// A loader is not thread-safe and costly to build, so each thread keeps its own.
private val loader: ThreadLocal<YamlLoader> = ThreadLocal.withInitial { YamlLoader() }

private val RESERVED_WORDS = setOf("true", "false", "yes", "no", "on", "off", "y", "n", "null")

object Yaml : ConfigFormat {
    override fun parse(text: String): Any? =
        try {
            loader.get().load(text)
        } catch (e: MarkedYAMLException) {
            throw syntaxError(e)
        } catch (e: YAMLException) {
            throw SerializationException(e.message.orEmpty(), e)
        }

    override fun write(root: Map<String, Any?>): String {
        val out = StringBuilder(256)
        if (root.isEmpty()) out.append("{}\n") else out.writeMap(root, indent = 0, continuesLine = false)
        return out.toString()
    }
}

private fun syntaxError(e: MarkedYAMLException): SerializationException {
    val mark = e.problemMark ?: return SerializationException(e.message.orEmpty(), e)
    val problem = e.problem ?: e.context.orEmpty()
    // SnakeYAML names a tab "\\t(TAB)" and only rejects one where indentation goes.
    val isTab = "(TAB)" in problem
    return SerializationException(
        reason = "invalid YAML: $problem",
        cause = e,
        title = if (isTab) "tab used for indentation" else problem,
        label = if (isTab) "a tab" else null,
        help = if (isTab) "YAML allows only spaces: replace the tab with 2 spaces" else null,
        line = mark.line + 1,
        column = mark.column + 1,
    )
}

/** Where the key and value at [path] are in the YAML [text]; marks count code points. */
internal fun locateInYaml(text: String, path: List<Any>): Located? {
    var node: Node = loader.get().compose(text) ?: return null
    var found: Located? = null
    for (key in path) {
        val current = node
        val (keyNode, valueNode) = when (current) {
            is MappingNode -> current.value.firstOrNull { (it.keyNode as? ScalarNode)?.value == key.toString() }?.let { it.keyNode to it.valueNode }
            is SequenceNode -> (key as? Int)?.let { current.value.getOrNull(it) }?.let { it to it }
            else -> null
        } ?: break
        found = Located(key = spanOf(keyNode), value = spanOf(valueNode))
        node = valueNode
    }
    return found
}

private fun spanOf(node: Node): Span {
    val start = node.startMark
    val end = node.endMark
    val length = if (end.line == start.line) end.column - start.column else Int.MAX_VALUE
    return Span(line = start.line + 1, column = start.column + 1, length = length)
}

// continuesLine: the first line goes right after a "- " that is already written, so it gets no indentation.
private fun StringBuilder.writeMap(map: Map<*, *>, indent: Int, continuesLine: Boolean) {
    val section = map as? Section
    var continues = continuesLine
    section?.header?.let {
        writeComment(it, indent, continues)
        continues = false
        if (indent == 0) append('\n')
    }
    for ((key, value) in map) {
        section?.comments?.get(key.toString())?.let {
            writeComment(it, indent, continues)
            continues = false
        }
        if (!continues) appendIndent(indent)
        continues = false
        appendString(key.toString())
        append(':')
        writeValue(value, indent + 2, afterKey = true)
    }
}

private fun StringBuilder.writeList(list: List<*>, indent: Int, continuesLine: Boolean) {
    list.forEachIndexed { index, item ->
        if (!(continuesLine && index == 0)) appendIndent(indent)
        append("- ")
        writeValue(item, indent + 2, afterKey = false)
    }
}

// A non-empty map or list is a block: after "key:" it starts on the next line, after "- " it continues the line.
private fun StringBuilder.writeValue(value: Any?, indent: Int, afterKey: Boolean) {
    when {
        value is Map<*, *> && value.isNotEmpty() -> {
            if (afterKey) append('\n')
            writeMap(value, indent, continuesLine = !afterKey)
        }
        value is List<*> && value.isNotEmpty() -> {
            if (afterKey) append('\n')
            writeList(value, indent, continuesLine = !afterKey)
        }
        else -> {
            if (afterKey) append(' ')
            appendScalar(value)
            append('\n')
        }
    }
}

private fun StringBuilder.appendScalar(value: Any?) {
    when (value) {
        null -> append("null")
        is Map<*, *> -> append("{}")
        is List<*> -> append("[]")
        is String -> appendString(value)
        is Boolean -> append(value)
        is Number -> appendNumber(value)
        else -> unsupported(value)
    }
}

private fun StringBuilder.appendNumber(value: Number) {
    val text = value.toString()
    val exponent = text.indexOf('E')
    when {
        text == "NaN" -> append(".nan")
        text == "Infinity" -> append(".inf")
        text == "-Infinity" -> append("-.inf")
        // YAML 1.1 floats need a sign in the exponent, or SnakeYAML reads "1.0E10" back as a String.
        exponent >= 0 && text[exponent + 1] != '-' -> append(text, 0, exponent + 1).append('+').append(text, exponent + 1, text.length)
        else -> append(text)
    }
}

private fun StringBuilder.writeComment(text: String, indent: Int, continuesLine: Boolean) {
    text.lineSequence().forEachIndexed { index, line ->
        if (!(continuesLine && index == 0)) appendIndent(indent)
        append('#')
        if (line.isNotEmpty()) append(' ').append(line)
        append('\n')
    }
}

private fun StringBuilder.appendIndent(indent: Int) {
    repeat(indent) { append(' ') }
}

private fun StringBuilder.appendString(text: String) {
    if (isPlain(text)) append(text) else appendQuoted(text)
}

private fun isPlain(text: String): Boolean {
    // Starting with a letter rules out numbers, dates, indicators and ".nan"; the rest is checked below.
    if (text.isEmpty() || !text[0].isLetter()) return false
    if (text.last().isWhitespace() || text.last() == ':') return false
    if (text.length <= 5 && text.lowercase() in RESERVED_WORDS) return false
    for (i in text.indices) {
        val c = text[i]
        if (c.isISOControl()) return false
        if (c == '#' && text[i - 1] == ' ') return false
        if (c == ':' && text[i + 1] == ' ') return false
    }
    return true
}
