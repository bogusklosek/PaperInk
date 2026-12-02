package dev.klosek.paperink.core.serialization

import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import kotlin.jvm.internal.DefaultConstructorMarker

// A class is read from its Kotlin @Metadata and called through Java reflection. kotlin-reflect does the same,
// but loads over a thousand classes and costs a few hundred milliseconds the first time.

private val GETTER_TYPE: MethodType = MethodType.methodType(Any::class.java, Any::class.java)
private val SETTER_TYPE: MethodType = MethodType.methodType(Void.TYPE, Any::class.java, Any::class.java)

internal class KotlinParameter(val name: String, val hasDefault: Boolean)

/** The primary constructor of a Kotlin class. */
internal class KotlinConstructor(
    val parameters: List<KotlinParameter>,
    private val constructor: Constructor<*>,
    private val withDefaults: Constructor<*>?,
) {
    // A parameter that takes its default still needs a value of its type, and null does not fit a primitive.
    private val placeholders: Array<Any?> = constructor.parameterTypes.map { zeroOf(it) }.toTypedArray()

    /** [arguments] are in parameter order; where [defaulted] is true, the parameter takes its default instead. */
    fun call(arguments: Array<Any?>, defaulted: BooleanArray): Any {
        if (defaulted.none { it }) return constructor.newInstance(*arguments)
        val withDefaults = checkNotNull(withDefaults) { "${constructor.declaringClass.name} has no constructor for default values" }
        // Kotlin's synthetic constructor takes the arguments, an Int bit mask per 32 parameters, then an unused marker.
        val count = parameters.size
        val masks = IntArray((count + 31) / 32)
        val all = arguments.copyOf(count + masks.size + 1)
        for (index in 0 until count) {
            if (defaulted[index]) {
                masks[index / 32] = masks[index / 32] or (1 shl (index % 32))
                all[index] = placeholders[index]
            }
        }
        masks.forEachIndexed { index, mask -> all[count + index] = mask }
        return withDefaults.newInstance(*all)
    }
}

/** A property with a backing field, read and written through its accessors, or through the field when it has none. */
internal class KotlinProperty(
    val name: String,
    val type: DeclaredType,
    val isVar: Boolean,
    val isPrivate: Boolean,
    val isTransient: Boolean,
    /** The annotations written on the property, such as @Comment. */
    val annotations: List<Annotation>,
    private val getter: MethodHandle,
    private val setter: MethodHandle?,
) {
    inline fun <reified A : Annotation> annotation(): A? = annotations.filterIsInstance<A>().firstOrNull()

    fun get(owner: Any): Any? = getter.invoke(owner)

    fun set(owner: Any, value: Any?) {
        checkNotNull(setter) { "$name is not a var" }.invoke(owner, value)
    }
}

/** The primary constructor of [jvmClass], or null if it is not a Kotlin class or has none. */
internal fun primaryConstructor(jvmClass: Class<*>): KotlinConstructor? {
    val parameters = readClassMetadata(jvmClass)?.primaryConstructor ?: return null
    // The metadata leaves out a constructor's JVM signature when it is the plain one, so the parameters are matched
    // by the types of their fields. A parameter that is not a property has no field and matches any type.
    val fields = jvmClass.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.associateBy { it.name }
    val types = parameters.map { fields[it.name]?.type }
    val masks = List((parameters.size + 31) / 32) { Int::class.java }
    val constructor = jvmClass.constructorTaking(types) ?: return null
    // Kotlin generates the constructor for default values only when a parameter has one.
    val withDefaults = if (parameters.any { it.hasDefault }) jvmClass.constructorTaking(types + masks + DefaultConstructorMarker::class.java) else null
    constructor.setAccessible(true)
    withDefaults?.setAccessible(true)
    return KotlinConstructor(parameters = parameters, constructor = constructor, withDefaults = withDefaults)
}

// Exact types win. A wider parameter type covers a parameter that only shares its name with a property, as in
// `class Names(names: Collection<String>) { val names = names.toList() }`.
private fun Class<*>.constructorTaking(types: List<Class<*>?>): Constructor<*>? {
    val constructors = declaredConstructors
    return constructors.firstOrNull { it.accepts(types, exactly = true) } ?: constructors.firstOrNull { it.accepts(types, exactly = false) }
}

// A null type matches any parameter type.
private fun Constructor<*>.accepts(types: List<Class<*>?>, exactly: Boolean): Boolean {
    val actual = parameterTypes
    return actual.size == types.size &&
        types.withIndex().all { (index, type) -> type == null || if (exactly) actual[index] == type else actual[index].isAssignableFrom(type) }
}

/** The properties of [jvmClass] that have a backing field: base class first, each class in the order of declaration. */
internal fun storedProperties(jvmClass: Class<*>): List<KotlinProperty> =
    generateSequence(jvmClass) { it.superclass }
        .takeWhile { it != Any::class.java }
        .toList()
        .asReversed()
        .flatMap { declaredStoredProperties(it) }

private fun declaredStoredProperties(jvmClass: Class<*>): List<KotlinProperty> {
    val properties = readClassMetadata(jvmClass)?.properties?.associateBy { it.name } ?: return emptyList()
    return jvmClass.declaredFields
        .filter { !Modifier.isStatic(it.modifiers) }
        .mapNotNull { field -> properties[field.name]?.let { storedProperty(owner = jvmClass, property = it, field = field) } }
}

private fun storedProperty(owner: Class<*>, property: MetadataProperty, field: Field): KotlinProperty {
    val lookup = MethodHandles.lookup()
    field.setAccessible(true)
    val accessors = property.accessors
    val getter = accessors.getter?.let { owner.getDeclaredMethod(it).apply { setAccessible(true) } }
    val setter = accessors.setter?.let { owner.getDeclaredMethod(it, field.type).apply { setAccessible(true) } }
    val annotated = accessors.annotations?.let { owner.getDeclaredMethod(it) }
    return KotlinProperty(
        name = property.name,
        type = DeclaredType.of(javaType = field.genericType, kotlinType = property.type),
        isVar = property.isVar,
        isPrivate = property.isPrivate,
        isTransient = Modifier.isTransient(field.modifiers),
        annotations = annotated?.annotations?.toList().orEmpty(),
        getter = (if (getter != null) lookup.unreflect(getter) else lookup.unreflectGetter(field)).asType(GETTER_TYPE),
        setter = when {
            !property.isVar -> null
            setter != null -> lookup.unreflect(setter).asType(SETTER_TYPE)
            else -> lookup.unreflectSetter(field).asType(SETTER_TYPE)
        },
    )
}

// A new array of a primitive type holds that type's zero.
private fun zeroOf(type: Class<*>): Any? = if (type.isPrimitive) java.lang.reflect.Array.get(java.lang.reflect.Array.newInstance(type, 1), 0) else null
