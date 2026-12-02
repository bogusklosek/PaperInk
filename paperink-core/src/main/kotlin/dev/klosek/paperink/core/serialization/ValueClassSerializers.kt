package dev.klosek.paperink.core.serialization

import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.lang.reflect.Method

private val ANY_TO_ANY: MethodType = MethodType.methodType(Any::class.java, Any::class.java)

/** Writes a value class as the value it wraps, and reads one through its init checks. */
internal class ValueClassSerializer(private val valueClass: Class<*>, private val wrapped: Slot) : TypeSerializer<Any> {
    private val methods = ValueClassMethods(valueClass)

    override fun serialize(value: Any): Any =
        checkNotNull(wrapped.write(methods.unbox.invoke(value))) { "a ${valueClass.simpleName} that wraps null has nothing to write" }

    override fun deserialize(raw: Any): Any = methods.create.invoke(wrapped.read(raw))
}

/**
 * Lets the serializer of a value class work where the JVM holds the value it wraps, as it keeps a non-null Duration
 * in a long field: a value is boxed before [boxed] writes it and unboxed after [boxed] reads it.
 */
internal class UnboxedSerializer(valueClass: Class<*>, private val boxed: TypeSerializer<Any>) : TypeSerializer<Any> {
    private val methods = ValueClassMethods(valueClass)

    override fun serialize(value: Any): Any = boxed.serialize(methods.box.invoke(value))

    override fun deserialize(raw: Any): Any = methods.unbox.invoke(boxed.deserialize(raw))
}

/** The static methods Kotlin compiles into every value class, taking and returning Any. */
private class ValueClassMethods(valueClass: Class<*>) {
    private val unboxMethod = valueClass.getDeclaredMethod("unbox-impl")

    /** Returns the value a value class wraps. */
    val unbox: MethodHandle = handleOf(unboxMethod)

    /** Wraps a value without the init checks, for a value that came out of a value class. */
    val box: MethodHandle = handleOf(valueClass.getDeclaredMethod("box-impl", unboxMethod.returnType))

    /** Runs the init checks on a value, then wraps it. */
    val create: MethodHandle = MethodHandles.filterReturnValue(handleOf(valueClass.getDeclaredMethod("constructor-impl", unboxMethod.returnType)), box)
}

private fun handleOf(method: Method): MethodHandle {
    method.isAccessible = true
    return MethodHandles.lookup().unreflect(method).asType(ANY_TO_ANY)
}
