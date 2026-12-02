package dev.klosek.paperink.core.serialization

import kotlin.reflect.KClass

/**
 * Finds the [TypeSerializer] for a type: String, Char, Boolean, numbers, UUID, Duration (as text such as 1m 30s), enums,
 * Any, lists, sets, maps, value classes (as the value they wrap) and Kotlin classes are built in, anything else needs [register]. Register before you ask for a serializer: a type
 * that was already resolved keeps the ones it found. Thread-safe.
 */
class SerializerRegistry {
    private val custom = HashMap<Class<*>, TypeSerializer<Any>>()
    private val resolved = HashMap<DeclaredType, Slot>()

    /** Uses [serializer] for exactly [type], replacing a built-in one. */
    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun <T : Any> register(type: KClass<T>, serializer: TypeSerializer<T>) {
        custom[type.javaObjectType] = serializer as TypeSerializer<Any>
        resolved.clear()
    }

    inline fun <reified T : Any> register(serializer: TypeSerializer<T>): Unit = register(T::class, serializer)

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> serializerFor(type: KClass<T>): TypeSerializer<T> = serializerOfClass(type.javaObjectType) as TypeSerializer<T>

    internal fun serializerOfClass(type: Class<*>): TypeSerializer<Any> = slotFor(DeclaredType.of(type)).serializer

    @Synchronized
    internal fun slotFor(type: DeclaredType): Slot =
        resolved.getOrPut(type) { Slot(serializer = serializerOf(type), isNullable = type.isNullable, typeName = type.name) }

    @Suppress("UNCHECKED_CAST")
    private fun serializerOf(type: DeclaredType): TypeSerializer<Any> {
        val java = type.jvmClass
        if (type.isUnboxed) return UnboxedSerializer(valueClass = java, boxed = slotFor(type.copy(isUnboxed = false)).serializer)
        custom[java]?.let { return it }
        BUILTIN_SERIALIZERS[java]?.let { return it as TypeSerializer<Any> }
        return when {
            java.isAnnotationPresent(JvmInline::class.java) -> ValueClassSerializer(valueClass = java, wrapped = slotFor(storedProperties(java).single().type))
            java == Any::class.java -> AnySerializer(this)
            Enum::class.java.isAssignableFrom(java) -> EnumSerializer(if (java.isEnum) java else java.superclass)
            Map::class.java.isAssignableFrom(java) -> MapSerializer(
                keySlot = slotFor(type.argument(0)),
                valueSlot = slotFor(type.argument(1)),
                type = java,
                keyClass = type.argument(0).jvmClass,
            )
            Iterable::class.java.isAssignableFrom(java) -> CollectionSerializer(
                element = slotFor(type.argument(0)),
                type = java,
                elementClass = type.argument(0).jvmClass,
            )
            else -> ObjectSerializer(java, this)
        }
    }
}
