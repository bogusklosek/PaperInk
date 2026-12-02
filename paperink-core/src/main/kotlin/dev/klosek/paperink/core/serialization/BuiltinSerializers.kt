package dev.klosek.paperink.core.serialization

import java.util.UUID
import kotlin.time.Duration

// Keyed by the boxed class, which is how DeclaredType holds an Int.
internal val BUILTIN_SERIALIZERS: Map<Class<*>, TypeSerializer<*>> = mapOf(
    String::class.java to ScalarSerializer("String") { it as? String },
    Char::class.javaObjectType to ScalarSerializer<Char>(typeName = "Char", write = { it.toString() }) { (it as? String)?.singleOrNull() },
    Boolean::class.javaObjectType to ScalarSerializer("Boolean") {
        when (it) {
            is Boolean -> it
            is String -> it.toBooleanStrictOrNull()
            else -> null
        }
    },
    Byte::class.javaObjectType to ScalarSerializer("Byte") { integral(it)?.takeIf { n -> n in Byte.MIN_VALUE..Byte.MAX_VALUE }?.toByte() },
    Short::class.javaObjectType to ScalarSerializer("Short") { integral(it)?.takeIf { n -> n in Short.MIN_VALUE..Short.MAX_VALUE }?.toShort() },
    Int::class.javaObjectType to ScalarSerializer("Int") { integral(it)?.takeIf { n -> n in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt() },
    Long::class.javaObjectType to ScalarSerializer("Long") { integral(it) },
    Float::class.javaObjectType to ScalarSerializer("Float") { decimal(it)?.toFloat() },
    Double::class.javaObjectType to ScalarSerializer("Double") { decimal(it) },
    UUID::class.java to ScalarSerializer<UUID>(typeName = "UUID", write = { it.toString() }) { (it as? String)?.let(UUID::fromString) },
    Duration::class.java to ScalarSerializer<Duration>(typeName = "Duration", write = { it.toString() }) { (it as? String)?.let { text -> Duration.parse(text) } },
)

/** [read] returns null when the raw value is not a fit for the type, and may throw IllegalArgumentException for bad text. */
private class ScalarSerializer<T : Any>(
    private val typeName: String,
    private val write: (T) -> Any = { it },
    private val read: (Any) -> T?,
) : TypeSerializer<T> {
    override fun serialize(value: T): Any = write(value)

    override fun deserialize(raw: Any): T {
        val parsed = try {
            read(raw)
        } catch (e: IllegalArgumentException) {
            throw wrongValue(reason = "invalid $typeName '$raw': ${e.message}", plainExpected = plainType(typeName), raw = raw, cause = e)
        }
        return parsed ?: mismatch(typeName, raw)
    }
}

private fun integral(raw: Any): Long? =
    when (raw) {
        is Int, is Long, is Short, is Byte -> (raw as Number).toLong()
        is String -> raw.toLongOrNull()
        else -> null
    }

private fun decimal(raw: Any): Double? =
    when (raw) {
        is Number -> raw.toDouble()
        is String -> raw.toDoubleOrNull()
        else -> null
    }
