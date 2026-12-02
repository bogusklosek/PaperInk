package dev.klosek.paperink.core.format

import dev.klosek.paperink.core.serialization.SerializationException

interface ConfigFormat {
    /** Throws [SerializationException] on malformed text. */
    fun parse(text: String): Any?

    fun write(root: Map<String, Any?>): String
}

internal fun formatFor(fileName: String): ConfigFormat =
    when (fileName.substringAfterLast('.').lowercase()) {
        "json" -> Json
        "toml" -> Toml
        else -> Yaml
    }

// JSON escapes, which YAML and TOML basic strings accept too.
internal fun StringBuilder.appendQuoted(text: String): StringBuilder {
    append('"')
    for (c in text) {
        when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c.isISOControl() -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
    }
    return append('"')
}

internal fun unsupported(value: Any): Nothing =
    throw SerializationException("cannot write ${value.javaClass.name}: a TypeSerializer must return a String, Number, Boolean, List or Map")
