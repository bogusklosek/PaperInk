package dev.klosek.paperink.core.serialization

import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.WildcardType

/** The declared type of a value: its class (boxed, so an Int is an Integer), type arguments and nullability. */
internal data class DeclaredType(
    val jvmClass: Class<*>,
    val arguments: List<DeclaredType>,
    val isNullable: Boolean,
    /** A value class held as the value it wraps, as the JVM keeps a non-null Duration in a long field. */
    val isUnboxed: Boolean = false,
) {
    /** The Kotlin name, so an Int reads as Int and not Integer. */
    val name: String get() = jvmClass.kotlin.simpleName ?: jvmClass.name

    // A star projection (List<*>) or a raw class has no argument, so it reads as Any?.
    fun argument(index: Int): DeclaredType = arguments.getOrElse(index) { ANY }

    companion object {
        private val ANY = DeclaredType(jvmClass = Any::class.java, arguments = emptyList(), isNullable = true)

        fun of(jvmClass: Class<*>): DeclaredType = of(javaType = jvmClass, kotlinType = null)

        /** Java gives the classes and [kotlinType] the nullability and value classes; without it a type is nullable, as a Java one is. */
        fun of(javaType: Type, kotlinType: KotlinType?): DeclaredType {
            val isNullable = kotlinType?.isNullable ?: true
            val valueClass = kotlinType?.valueClass
            if (valueClass != null && javaType != valueClass) {
                return DeclaredType(jvmClass = valueClass, arguments = emptyList(), isNullable = isNullable, isUnboxed = true)
            }
            return when (javaType) {
                is Class<*> -> DeclaredType(jvmClass = javaType.kotlin.javaObjectType, arguments = emptyList(), isNullable = isNullable)
                is ParameterizedType -> DeclaredType(
                    jvmClass = javaType.rawType as Class<*>,
                    arguments = javaType.actualTypeArguments.mapIndexed { index, argument ->
                        of(javaType = argument, kotlinType = kotlinType?.arguments?.getOrNull(index))
                    },
                    isNullable = isNullable,
                )
                is WildcardType -> of(javaType = javaType.upperBounds.first(), kotlinType = kotlinType)
                else -> throw SerializationException("cannot serialize $javaType: a type parameter has no class")
            }
        }
    }
}
