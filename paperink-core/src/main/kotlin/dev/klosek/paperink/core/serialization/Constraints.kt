package dev.klosek.paperink.core.serialization

import dev.klosek.paperink.core.annotation.Pattern
import dev.klosek.paperink.core.annotation.Range

/** The @Range and @Pattern of one property, checked on every value read from a file or written to one. */
internal class Constraints private constructor(
    private val range: Range?,
    private val pattern: Regex?,
) {
    fun check(value: Any?) {
        if (range != null && value is Number && !value.isIn(range)) throw outOfRange(value = value, range = range)
        if (pattern != null && value is String && !pattern.matches(value)) throw noMatch(value = value, pattern = pattern)
    }

    companion object {
        /** Null when [property] has neither annotation; [owner] names its class in errors. */
        fun of(property: KotlinProperty, owner: String): Constraints? {
            val range = property.annotation<Range>()
            val pattern = property.annotation<Pattern>()
            if (range == null && pattern == null) return null
            val type = property.type
            if (range != null && !Number::class.java.isAssignableFrom(type.jvmClass)) {
                throw SerializationException("$owner.${property.name}: @Range fits only numbers, not ${type.name}")
            }
            if (pattern != null && type.jvmClass != String::class.java) {
                throw SerializationException("$owner.${property.name}: @Pattern fits only String, not ${type.name}")
            }
            return Constraints(range = range, pattern = pattern?.let { Regex(it.regex) })
        }
    }
}

// Whole numbers compare exactly; anything else, such as a Double, compares as a Double.
private fun Number.isIn(range: Range): Boolean =
    when (this) {
        is Byte, is Short, is Int, is Long -> toLong() in range.min..range.max
        else -> toDouble() in range.min.toDouble()..range.max.toDouble()
    }

private fun outOfRange(value: Number, range: Range): SerializationException {
    val allowed = when {
        range.min == Long.MIN_VALUE -> "at most ${range.max}"
        range.max == Long.MAX_VALUE -> "at least ${range.min}"
        else -> "from ${range.min} to ${range.max}"
    }
    return SerializationException(reason = "must be $allowed but was $value", title = "$value is out of range", label = "must be $allowed")
}

private fun noMatch(value: String, pattern: Regex): SerializationException =
    SerializationException(
        reason = "must match ${pattern.pattern} but was '$value'",
        title = "'$value' does not match the required pattern",
        label = "must match ${pattern.pattern}",
    )
