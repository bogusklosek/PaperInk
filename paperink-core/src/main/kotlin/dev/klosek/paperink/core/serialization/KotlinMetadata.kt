package dev.klosek.paperink.core.serialization

// Reads the parts of a class's Kotlin @Metadata that the serializers need: the primary constructor and the properties.
// JetBrains' metadata library reads all of it, but loads about 550 classes and takes ~80 ms the first time a config loads.
// Field numbers come from metadata.proto and jvm_metadata.proto, flag bits from Flags.java, in the Kotlin repository.

private const val CLASS_KIND = 1
private const val UTF8_MODE_MARKER = '\u0000'

private const val DEFAULT_CONSTRUCTOR_FLAGS = 6 // public, primary
private const val DEFAULT_PROPERTY_FLAGS = 518 // public, final, a val with a getter
private const val IS_SECONDARY = 1 shl 4
private const val DECLARES_DEFAULT = 1 shl 1
private const val IS_VAR = 1 shl 8
private const val VISIBILITY_SHIFT = 1
private const val VISIBILITY_BITS = 0b111
private const val PRIVATE = 1
private const val PRIVATE_TO_THIS = 4

private const val VARINT = 0
private const val FIXED64 = 1
private const val LENGTH_DELIMITED = 2
private const val FIXED32 = 5

private const val DESC_TO_CLASS_ID = 2

/**
 * A Kotlin type as far as the serializers care: its nullability, its type arguments (null for a star projection) and,
 * when it is a value class, that class, which the JVM may hold as the value it wraps.
 */
internal class KotlinType(val isNullable: Boolean, val arguments: List<KotlinType?>, val valueClass: Class<*>?)

/** The JVM names of a property's getter, setter and the synthetic method that holds its annotations; null if absent. */
internal class JvmAccessors(val getter: String?, val setter: String?, val annotations: String?)

internal class MetadataProperty(
    val name: String,
    val type: KotlinType,
    val isVar: Boolean,
    val isPrivate: Boolean,
    val accessors: JvmAccessors,
)

internal class ClassMetadata(
    /** The parameters of the primary constructor, or null if the class has none. */
    val primaryConstructor: List<KotlinParameter>?,
    val properties: List<MetadataProperty>,
)

/** The metadata of [jvmClass], or null if Kotlin did not compile it as a class (a Java class, a file facade, a lambda). */
internal fun readClassMetadata(jvmClass: Class<*>): ClassMetadata? {
    val metadata = jvmClass.getAnnotation(Metadata::class.java) ?: return null
    if (metadata.kind != CLASS_KIND) return null
    val bytes = metadataBytes(jvmClass, metadata.data1)
    val reader = ProtoReader(bytes = bytes, start = 0, end = bytes.size)
    // The string table comes first. Its records only rewrite class names, so any other name's index points straight into data2.
    val classNames = readClassNames(reader.message(), names = metadata.data2)
    return readClass(reader, names = NameTable(names = metadata.data2, classNames = classNames, loader = jvmClass.classLoader))
}

// StringTableTypes: record = 1. Record: range = 1, operation = 3; a record covers the next `range` names.
// Kotlin writes a class name as a JVM descriptor, such as Lkotlin/time/Duration;, unless it is one of its predefined names.
private fun readClassNames(reader: ProtoReader, names: Array<String>): Array<String?> {
    val classNames = arrayOfNulls<String>(names.size)
    var first = 0
    while (reader.next()) {
        if (reader.field != 1) {
            reader.skip()
            continue
        }
        val record = reader.message()
        var range = 1
        var operation = 0
        while (record.next()) {
            when (record.field) {
                1 -> range = record.int()
                3 -> operation = record.int()
                else -> record.skip()
            }
        }
        if (operation == DESC_TO_CLASS_ID) {
            for (index in first until minOf(a = first + range, b = names.size)) {
                classNames[index] = names[index].removeSurrounding(prefix = "L", suffix = ";").replace(oldChar = '/', newChar = '.')
            }
        }
        first += range
    }
    return classNames
}

// Kotlin writes the protobuf bytes as strings, one char per byte, after a '\u0000' that marks this encoding.
private fun metadataBytes(jvmClass: Class<*>, data: Array<String>): ByteArray {
    // shortcut: reads only the UTF-8 mode kotlinc writes; the 8-to-7 mode needs -Dkotlin.jvm.serialization.use8to7
    // at compile time, port BitEncoding.decode7to8 if a class compiled that way ever shows up
    require(data.firstOrNull()?.firstOrNull() == UTF8_MODE_MARKER) { "${jvmClass.name}: unsupported Kotlin metadata encoding" }
    val text = data.joinToString(separator = "")
    return ByteArray(text.length - 1) { text[it + 1].code.toByte() }
}

// Class: constructor = 8, property = 10, type_table = 30.
private fun readClass(reader: ProtoReader, names: NameTable): ClassMetadata {
    val constructors = mutableListOf<ProtoReader>()
    val properties = mutableListOf<ProtoReader>()
    var types = TypeTable(types = emptyList(), firstNullable = -1, names = names)
    while (reader.next()) {
        when (reader.field) {
            8 -> constructors += reader.message()
            10 -> properties += reader.message()
            30 -> types = readTypeTable(reader.message(), names)
            else -> reader.skip()
        }
    }
    // The type table comes after the properties that point into it, so they are read once it is known.
    return ClassMetadata(
        primaryConstructor = constructors.firstNotNullOfOrNull { readPrimaryConstructor(it, names) },
        properties = properties.map { readProperty(reader = it, names = names, types = types) },
    )
}

// Constructor: flags = 1, value_parameter = 2.
private fun readPrimaryConstructor(reader: ProtoReader, names: NameTable): List<KotlinParameter>? {
    var flags = DEFAULT_CONSTRUCTOR_FLAGS
    val parameters = mutableListOf<KotlinParameter>()
    while (reader.next()) {
        when (reader.field) {
            1 -> flags = reader.int()
            2 -> parameters += readParameter(reader.message(), names)
            else -> reader.skip()
        }
    }
    return parameters.takeIf { flags and IS_SECONDARY == 0 }
}

// ValueParameter: flags = 1, name = 2.
private fun readParameter(reader: ProtoReader, names: NameTable): KotlinParameter {
    var flags = 0
    var name: String? = null
    while (reader.next()) {
        when (reader.field) {
            1 -> flags = reader.int()
            2 -> name = names[reader.int()]
            else -> reader.skip()
        }
    }
    return KotlinParameter(name = checkNotNull(name) { "a constructor parameter has no name" }, hasDefault = flags and DECLARES_DEFAULT != 0)
}

// Property: flags = 11, name = 2, return_type = 3, return_type_id = 9, the JVM extension property_signature = 100.
private fun readProperty(reader: ProtoReader, names: NameTable, types: TypeTable): MetadataProperty {
    var flags = DEFAULT_PROPERTY_FLAGS
    var name: String? = null
    var type: KotlinType? = null
    var accessors = JvmAccessors(getter = null, setter = null, annotations = null)
    while (reader.next()) {
        when (reader.field) {
            2 -> name = names[reader.int()]
            3 -> type = readType(reader.message(), types = types, names = names)
            9 -> type = types[reader.int()]
            11 -> flags = reader.int()
            100 -> accessors = readAccessors(reader.message(), names)
            else -> reader.skip()
        }
    }
    val visibility = (flags shr VISIBILITY_SHIFT) and VISIBILITY_BITS
    return MetadataProperty(
        name = checkNotNull(name) { "a property has no name" },
        type = checkNotNull(type) { "property ${name} has no type" },
        isVar = flags and IS_VAR != 0,
        isPrivate = visibility == PRIVATE || visibility == PRIVATE_TO_THIS,
        accessors = accessors,
    )
}

// JvmPropertySignature: synthetic_method = 2, getter = 3, setter = 4.
private fun readAccessors(reader: ProtoReader, names: NameTable): JvmAccessors {
    var getter: String? = null
    var setter: String? = null
    var annotations: String? = null
    while (reader.next()) {
        when (reader.field) {
            2 -> annotations = readMethodName(reader.message(), names)
            3 -> getter = readMethodName(reader.message(), names)
            4 -> setter = readMethodName(reader.message(), names)
            else -> reader.skip()
        }
    }
    return JvmAccessors(getter = getter, setter = setter, annotations = annotations)
}

// JvmMethodSignature: name = 1.
private fun readMethodName(reader: ProtoReader, names: NameTable): String? {
    var name: String? = null
    while (reader.next()) {
        if (reader.field == 1) name = names[reader.int()] else reader.skip()
    }
    return name
}

// Type: argument = 2, nullable = 3, class_name = 6.
private fun readType(reader: ProtoReader, types: TypeTable, names: NameTable): KotlinType {
    var isNullable = false
    var valueClass: Class<*>? = null
    val arguments = mutableListOf<KotlinType?>()
    while (reader.next()) {
        when (reader.field) {
            2 -> arguments += readArgument(reader.message(), types = types, names = names)
            3 -> isNullable = reader.int() != 0
            6 -> valueClass = names.valueClass(reader.int())
            else -> reader.skip()
        }
    }
    return KotlinType(isNullable = isNullable, arguments = arguments, valueClass = valueClass)
}

// Type.Argument: type = 2, type_id = 3. A star projection has neither.
private fun readArgument(reader: ProtoReader, types: TypeTable, names: NameTable): KotlinType? {
    var type: KotlinType? = null
    while (reader.next()) {
        when (reader.field) {
            2 -> type = readType(reader.message(), types = types, names = names)
            3 -> type = types[reader.int()]
            else -> reader.skip()
        }
    }
    return type
}

// TypeTable: type = 1, first_nullable = 2.
private fun readTypeTable(reader: ProtoReader, names: NameTable): TypeTable {
    val types = mutableListOf<ProtoReader>()
    var firstNullable = -1
    while (reader.next()) {
        when (reader.field) {
            1 -> types += reader.message()
            2 -> firstNullable = reader.int()
            else -> reader.skip()
        }
    }
    return TypeTable(types = types, firstNullable = firstNullable, names = names)
}

/** Types that the metadata refers to by index. Every type from [firstNullable] on is nullable, -1 means none. */
private class TypeTable(private val types: List<ProtoReader>, private val firstNullable: Int, private val names: NameTable) {
    operator fun get(index: Int): KotlinType {
        val type = readType(types[index].fromStart(), types = this, names = names)
        return if (firstNullable in 0..index) KotlinType(isNullable = true, arguments = type.arguments, valueClass = type.valueClass) else type
    }
}

/** The names that metadata refers to by index: data2, of which [classNames] holds the JVM names of the classes. */
private class NameTable(private val names: Array<String>, private val classNames: Array<String?>, private val loader: ClassLoader?) {
    operator fun get(index: Int): String = names[index]

    /** The value class that the class name at [index] names, or null for any other class. */
    fun valueClass(index: Int): Class<*>? {
        val name = classNames.getOrNull(index) ?: return null
        // A class that only Kotlin knows, such as kotlin.collections.MutableList, has no JVM class to find.
        val jvmClass = try {
            Class.forName(name, false, loader)
        } catch (e: ClassNotFoundException) {
            return null
        }
        return jvmClass.takeIf { it.isAnnotationPresent(JvmInline::class.java) }
    }
}

/** Reads the fields of one protobuf message, which spans [start, end) of [bytes]. */
private class ProtoReader(private val bytes: ByteArray, private val start: Int, private val end: Int) {
    private var position = start
    private var wireType = VARINT

    var field: Int = 0
        private set

    /** Moves to the next field; false at the end of the message. */
    fun next(): Boolean {
        if (position >= end) return false
        val tag = int()
        field = tag ushr 3
        wireType = tag and 7
        return true
    }

    fun int(): Int = varint().toInt()

    fun message(): ProtoReader {
        val length = int()
        check(length >= 0 && position + length <= end) { "Kotlin metadata is cut short" }
        return ProtoReader(bytes = bytes, start = position, end = position + length).also { position += length }
    }

    fun skip() {
        when (wireType) {
            VARINT -> varint()
            FIXED64 -> position += 8
            LENGTH_DELIMITED -> message()
            FIXED32 -> position += 4
            else -> error("Kotlin metadata has the unsupported protobuf wire type ${wireType}")
        }
    }

    fun fromStart(): ProtoReader = ProtoReader(bytes = bytes, start = start, end = end)

    private fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            check(position < end) { "Kotlin metadata is cut short" }
            val byte = bytes[position++].toInt()
            result = result or ((byte and 0x7F).toLong() shl shift)
            if (byte >= 0) return result
            shift += 7
        }
    }
}
