package dev.klosek.paperink.core.serialization

/**
 * Converts one type to and from the raw form a file holds: a String, Number, Boolean, or a List or Map of those.
 * [deserialize] must give back an equal value for what [serialize] produced.
 */
interface TypeSerializer<T> {
    fun serialize(value: T): Any

    /**
     * A map key arrives as a String, so numeric serializers should accept text.
     * Throws IllegalArgumentException when [raw] does not fit [T].
     */
    fun deserialize(raw: Any): T
}
