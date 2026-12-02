package dev.klosek.paperink.core.serialization

internal class Slot(
    val serializer: TypeSerializer<Any>,
    private val isNullable: Boolean,
    private val typeName: String,
) {
    fun write(value: Any?): Any? = if (value == null) null else serializer.serialize(value)

    fun read(raw: Any?): Any? =
        when {
            raw != null -> serializer.deserialize(raw)
            isNullable -> null
            else -> throw SerializationException(
                reason = "expected $typeName but was null",
                title = "the value is empty",
                label = "needs ${plainType(typeName)}",
                help = "write a value, or delete the line to use the default",
            )
        }
}

internal fun mismatch(expected: String, raw: Any, plainExpected: String = plainType(expected)): Nothing =
    throw wrongValue(reason = "expected $expected but was ${raw.javaClass.simpleName}", plainExpected = plainExpected, raw = raw)

/** Records where a failure inside [block] happened, a key or a list index, in front of the keys recorded deeper down. */
internal inline fun <R> at(key: Any, block: () -> R): R =
    try {
        block()
    } catch (e: SerializationException) {
        e.prependKey(key)
        throw e
    } catch (e: RuntimeException) {
        throw SerializationException(reason = e.message ?: e.javaClass.simpleName, cause = e).apply { prependKey(key) }
    }
