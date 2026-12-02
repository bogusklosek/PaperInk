package dev.klosek.paperink.core.serialization

import dev.klosek.paperink.core.annotation.Comment
import dev.klosek.paperink.core.annotation.Header
import java.lang.reflect.InvocationTargetException

/**
 * Maps a Kotlin class to a [Section]. A class with constructor parameters (a data class) gets one key per
 * constructor property, and a missing key falls back to the default, then to null; a `@Transient` one always takes
 * its default. A class with a constructor that takes nothing gets one key per public `var`, and a missing key keeps
 * its initial value; a public `val` is an error.
 * Field types are resolved on first use, so a class may contain itself.
 */
internal class ObjectSerializer(
    private val klass: Class<*>,
    private val registry: SerializerRegistry,
) : TypeSerializer<Any> {
    private class Field(
        val property: KotlinProperty,
        val slot: Slot,
        private val constraints: Constraints?,
    ) {
        val name: String = property.name

        fun read(raw: Any?): Any? = slot.read(raw).also { constraints?.check(it) }

        fun write(value: Any?): Any? {
            constraints?.check(value)
            return slot.write(value)
        }
    }

    private val name: String = klass.kotlin.simpleName ?: klass.name
    private val header: String? = klass.getAnnotation(Header::class.java)?.value
    private val constructor: KotlinConstructor = primaryConstructor(klass)
        ?: throw SerializationException("$name has no primary constructor: register a TypeSerializer for it")

    val usesProperties: Boolean = constructor.parameters.isEmpty()

    private val fields: List<Field> by lazy { if (usesProperties) propertyFields() else parameterFields() }

    private val fieldsByName: Map<String, Field> by lazy { fields.associateBy { it.name } }

    // The field of each constructor parameter, in order; null for a @Transient one.
    private val fieldOfParameter: List<Field?> by lazy { constructor.parameters.map { fieldsByName[it.name] } }

    /** The keys this class reads from a file. */
    val keys: Set<String> get() = fieldsByName.keys

    private val comments: Map<String, String> by lazy {
        fields.mapNotNull { field -> field.property.annotation<Comment>()?.let { field.name to it.value } }.toMap()
    }

    private fun parameterFields(): List<Field> {
        val properties = storedProperties(klass).associateBy { it.name }
        return constructor.parameters.mapNotNull { parameter ->
            val property = properties[parameter.name]
                ?: throw SerializationException("$name: constructor parameter '${parameter.name}' is not a property")
            when {
                !property.isTransient -> fieldOf(property)
                parameter.hasDefault -> null
                else -> throw SerializationException("$name.${parameter.name} is @Transient, so it needs a default value")
            }
        }
    }

    private fun propertyFields(): List<Field> =
        storedProperties(klass)
            .filter { !it.isTransient && !it.isPrivate }
            .distinctBy { it.name }
            .map { property ->
                if (!property.isVar) {
                    throw SerializationException("$name.${property.name} must be a var, or private or @Transient to stay out of the file")
                }
                fieldOf(property)
            }

    private fun fieldOf(property: KotlinProperty): Field =
        Field(
            property = property,
            slot = registry.slotFor(property.type),
            constraints = Constraints.of(property = property, owner = name),
        )

    /** The slot that reads [key], or null when no property has that name. */
    fun slotOfKey(key: String): Slot? = fieldsByName[key]?.slot

    /** Creates an instance of a class whose constructor takes nothing. */
    fun newInstance(): Any = create(arguments = emptyArray(), defaulted = BooleanArray(0))

    fun copy(from: Any, into: Any) {
        for (field in fields) field.property.set(into, field.property.get(from))
    }

    override fun serialize(value: Any): Any {
        val section = Section(header = header, comments = comments)
        for (field in fields) section[field.name] = at(field.name) { field.write(field.property.get(value)) }
        return section
    }

    override fun deserialize(raw: Any): Any {
        val map = raw as? Map<*, *> ?: mismatch(expected = name, raw = raw, plainExpected = "a section")
        return if (usesProperties) readProperties(map) else readConstructor(map)
    }

    private fun readProperties(map: Map<*, *>): Any {
        val instance = newInstance()
        for (field in fields) {
            if (map.containsKey(field.name)) field.property.set(instance, at(field.name) { field.read(map[field.name]) })
        }
        return instance
    }

    private fun readConstructor(map: Map<*, *>): Any {
        val parameters = constructor.parameters
        val arguments = arrayOfNulls<Any?>(parameters.size)
        val defaulted = BooleanArray(parameters.size)
        for ((index, parameter) in parameters.withIndex()) {
            val field = fieldOfParameter[index]
            when {
                field != null && map.containsKey(field.name) -> arguments[index] = at(field.name) { field.read(map[field.name]) }
                parameter.hasDefault -> defaulted[index] = true
                field != null && field.property.type.isNullable -> arguments[index] = null
                else -> throw SerializationException(reason = "$name: missing key '${parameter.name}'", title = "missing key ${parameter.name}")
            }
        }
        return create(arguments = arguments, defaulted = defaulted)
    }

    private fun create(arguments: Array<Any?>, defaulted: BooleanArray): Any =
        try {
            constructor.call(arguments, defaulted)
        } catch (e: InvocationTargetException) {
            throw SerializationException("cannot create $name: ${e.targetException.message}", e.targetException)
        } catch (e: IllegalArgumentException) {
            throw SerializationException("cannot create $name: ${e.message}", e)
        }
}
