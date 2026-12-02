package dev.klosek.paperink.core.serialization

/**
 * A value or a file that cannot be read or written. [message] is for developers: the file, the keys down to the
 * value, the [reason] and, for a syntax error, the [line] and [column]. [title], [label] and [help] say the same in
 * plain words, for the report a server admin reads.
 */
class SerializationException(
    val reason: String,
    cause: Throwable? = null,
    val title: String = reason,
    val label: String? = null,
    val help: String? = null,
    val line: Int = 0,
    val column: Int = 0,
) : IllegalArgumentException(reason, cause) {
    private val keys = ArrayList<Any>()

    /** The keys and list indexes from the top of the file down to the value; empty when no single value is at fault. */
    val path: List<Any> get() = keys

    /** The file that was read, once PaperInk knows it. */
    var source: String? = null
        internal set

    internal fun prependKey(key: Any) {
        keys.add(0, key)
    }

    override val message: String
        get() = buildString {
            source?.let { append(it).append(": ") }
            for (key in keys) append(key).append(": ")
            append(reason)
            if (line > 0) append(" at line ").append(line).append(", column ").append(column)
        }
}
