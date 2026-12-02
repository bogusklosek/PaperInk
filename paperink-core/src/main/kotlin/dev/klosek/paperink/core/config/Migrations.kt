package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.serialization.SerializationException

/** Steps that bring an old file up to the current [ConfigVersion], by editing its raw contents before it is read. */
class Migrations internal constructor() {
    private class Step(val from: Int, val to: Int, val change: RawEditor.() -> Unit)

    private val steps = ArrayList<Step>()

    fun from(version: Int): MigrationStart = MigrationStart(version)

    inner class MigrationStart internal constructor(private val from: Int) {
        infix fun to(version: Int): MigrationEnd {
            require(version > from) { "a migration goes up: from $from to $version" }
            return MigrationEnd(from, version)
        }
    }

    inner class MigrationEnd internal constructor(private val from: Int, private val to: Int) {
        infix fun migrate(change: RawEditor.() -> Unit) {
            steps += Step(from, to, change)
        }
    }

    internal fun apply(raw: MutableMap<String, Any?>, from: Int, to: Int) {
        var version = from
        while (version < to) {
            val step = steps.firstOrNull { it.from == version } ?: throw noMigrationFrom(version)
            step.change(RawEditor(raw))
            version = step.to
        }
        if (version != to) throw SerializationException("the migrations end at version $version, not $to")
    }
}

private fun noMigrationFrom(version: Int): SerializationException =
    SerializationException(
        reason = "no migration from version $version",
        title = "no migration from schema version $version",
        help = "this is a bug in the plugin: report it to its author",
    ).apply { prependKey(VERSION_KEY) }

/** The raw file contents, edited by key. A dot in a key path goes one level into a section: `"server.name"`. */
class RawEditor internal constructor(private val root: MutableMap<String, Any?>) {
    operator fun get(path: String): Any? = parentOf(path, create = false)?.get(path.substringAfterLast('.'))

    operator fun set(path: String, value: Any?) {
        parentOf(path, create = true)?.put(path.substringAfterLast('.'), value)
    }

    fun remove(path: String) {
        parentOf(path, create = false)?.remove(path.substringAfterLast('.'))
    }

    /** Moves the value at [from] to [to]; does nothing when [from] is not in the file. */
    fun rename(from: String, to: String) {
        val parent = parentOf(from, create = false) ?: return
        val key = from.substringAfterLast('.')
        if (parent.containsKey(key)) set(to, parent.remove(key))
    }

    @Suppress("UNCHECKED_CAST")
    private fun parentOf(path: String, create: Boolean): MutableMap<String, Any?>? {
        var current = root
        for (part in path.split('.').dropLast(1)) {
            val next = current[part] as? MutableMap<String, Any?>
            current = next ?: if (create) LinkedHashMap<String, Any?>().also { current[part] = it } else return null
        }
        return current
    }
}
