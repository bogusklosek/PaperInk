package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.serialization.SerializationException

// `$env(NAME)` in a text value is replaced with the environment variable NAME, so a secret can stay out of the file.
private const val PREFIX = "\$env("

// `$$env(NAME)` is the escape: it stays in the text as a literal `$env(NAME)`.
private const val ESCAPED = "\$\$env("
private val REFERENCE = Regex("(" + Regex.escape(ESCAPED) + "|" + Regex.escape(PREFIX) + ")([^()]*)\\)")

/**
 * Replaces each `$env(NAME)` in the text values of [raw] with the variable NAME, also inside longer text such as
 * `jdbc://$env(HOST):3306`. Returns the path of each changed value with its text as written, for [restoreEnvironment].
 */
internal fun resolveEnvironment(raw: Any?): Map<List<Any>, String> {
    val references = LinkedHashMap<List<Any>, String>()
    resolved(value = raw, path = ArrayList(), references = references)
    return references
}

/** Writes each text as written back over the value at its path in [tree], so a save keeps `$env(NAME)`, not the secret. */
@Suppress("UNCHECKED_CAST")
internal fun restoreEnvironment(tree: Any?, references: Map<List<Any>, String>) {
    for ((path, reference) in references) {
        val parent = path.dropLast(1).fold(tree) { node, key -> childOf(node = node, key = key) }
        val key = path.last()
        when {
            parent is MutableMap<*, *> && parent.containsKey(key) -> (parent as MutableMap<Any, Any?>)[key] = reference
            parent is MutableList<*> && key is Int && key < parent.size -> (parent as MutableList<Any?>)[key] = reference
        }
    }
}

// What goes in place of value: text with its references replaced, otherwise value itself with its contents resolved.
@Suppress("UNCHECKED_CAST")
private fun resolved(value: Any?, path: MutableList<Any>, references: MutableMap<List<Any>, String>): Any? {
    // contains() first: it is much cheaper than the regex, which most values never need.
    if (value is String && value.contains(PREFIX)) {
        val text = REFERENCE.replace(value) { if (it.groupValues[1] == ESCAPED) it.value.substring(1) else variable(name = it.groupValues[2], path = path) }
        if (text != value) references[path.toList()] = value
        return text
    }
    when (value) {
        is MutableMap<*, *> -> for (entry in (value as MutableMap<Any?, Any?>).entries) {
            path.add(entry.key.toString())
            entry.setValue(resolved(value = entry.value, path = path, references = references))
            path.removeAt(path.lastIndex)
        }
        is MutableList<*> -> {
            val list = value as MutableList<Any?>
            for (index in list.indices) {
                path.add(index)
                list[index] = resolved(value = list[index], path = path, references = references)
                path.removeAt(path.lastIndex)
            }
        }
    }
    return value
}

private fun variable(name: String, path: List<Any>): String =
    System.getenv(name) ?: throw SerializationException(
        reason = "environment variable $name is not set",
        label = "$name is not set",
        help = "set $name before the server starts, or write the value itself instead of \$env($name)",
    ).apply { path.asReversed().forEach { prependKey(it) } }

private fun childOf(node: Any?, key: Any): Any? =
    when (node) {
        is Map<*, *> -> node[key]
        is List<*> -> (key as? Int)?.let { node.getOrNull(it) }
        else -> null
    }
