package dev.klosek.paperink.core.config

import kotlin.reflect.KProperty1

/** A value that breaks a rule: [key] is the property, [problem] what is wrong with its value. */
internal class Violation(val key: String, val problem: String) {
    override fun toString(): String = "$key $problem"
}

class ConfigValidationException internal constructor(source: String, internal val violations: List<Violation>) :
    IllegalArgumentException("$source: ${violations.joinToString("; ")}") {
    val problems: List<String> = violations.map { it.toString() }
}

class Validation<T : Any> internal constructor() {
    private val rules = ArrayList<(T) -> Violation?>()

    /** A rule of your own: [problem] gets the property's value and returns what is wrong with it, or null. */
    fun <V> KProperty1<T, V>.rule(problem: (V) -> String?) {
        val property = this
        rules += { config -> problem(property.get(config))?.let { Violation(key = property.name, problem = it) } }
    }

    infix fun <V : Comparable<V>> KProperty1<T, V>.mustBeIn(range: ClosedRange<V>) {
        rule { if (it in range) null else "must be in $range but was $it" }
    }

    fun KProperty1<T, String>.mustNotBeBlank() {
        rule { if (it.isBlank()) "must not be blank" else null }
    }

    internal fun verify(config: T, source: String) {
        val violations = rules.mapNotNull { it(config) }
        if (violations.isNotEmpty()) throw ConfigValidationException(source, violations)
    }
}
