package dev.klosek.paperink.core.serialization

import java.util.EnumMap
import java.util.EnumSet
import java.util.NavigableMap
import java.util.NavigableSet
import java.util.SortedMap
import java.util.SortedSet
import java.util.TreeMap
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

internal class CollectionSerializer(
    val element: Slot,
    private val type: Class<*>,
    private val elementClass: Class<*>,
) : TypeSerializer<Any> {
    override fun serialize(value: Any): Any = (value as Iterable<*>).mapTo(ArrayList()) { element.write(it) }

    override fun deserialize(raw: Any): Any {
        val items = raw as? Collection<*> ?: mismatch("list", raw)
        val result = newCollection()
        items.forEachIndexed { index, item -> result.add(at(index) { element.read(item) }) }
        return result
    }

    @Suppress("UNCHECKED_CAST")
    private fun newCollection(): MutableCollection<Any?> =
        when (type) {
            Iterable::class.java, Collection::class.java, List::class.java, ArrayList::class.java -> ArrayList()
            Set::class.java, LinkedHashSet::class.java, HashSet::class.java -> LinkedHashSet()
            SortedSet::class.java, NavigableSet::class.java, TreeSet::class.java -> TreeSet<Any?>()
            EnumSet::class.java -> EnumSet.noneOf(enumClass(elementClass, type) as Class<Nothing>) as MutableCollection<Any?>
            else -> throw SerializationException("cannot create ${type.simpleName}: declare a List, Set or sorted set, or register a TypeSerializer")
        }
}

/** A key is written as the text of its raw value, so it must serialize to a String, Number or Boolean. */
internal class MapSerializer(
    private val keySlot: Slot,
    val valueSlot: Slot,
    private val type: Class<*>,
    private val keyClass: Class<*>,
) : TypeSerializer<Any> {
    override fun serialize(value: Any): Any {
        val result = LinkedHashMap<String, Any?>()
        for ((key, entry) in value as Map<*, *>) result[keyText(key)] = valueSlot.write(entry)
        return result
    }

    override fun deserialize(raw: Any): Any {
        val entries = raw as? Map<*, *> ?: mismatch("map", raw)
        val result = newMap()
        for ((key, entry) in entries) {
            val text = key.toString()
            result[at(text) { keySlot.read(text) }] = at(text) { valueSlot.read(entry) }
        }
        return result
    }

    private fun keyText(key: Any?): String {
        val raw = keySlot.serializer.serialize(key ?: throw SerializationException("map keys cannot be null"))
        return when (raw) {
            is String, is Number, is Boolean -> raw.toString()
            else -> throw SerializationException("map keys must serialize to a String, Number or Boolean, but ${raw.javaClass.simpleName} does not")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun newMap(): MutableMap<Any?, Any?> =
        when (type) {
            Map::class.java, LinkedHashMap::class.java, HashMap::class.java -> LinkedHashMap()
            SortedMap::class.java, NavigableMap::class.java, TreeMap::class.java -> TreeMap<Any?, Any?>()
            ConcurrentMap::class.java, ConcurrentHashMap::class.java -> ConcurrentHashMap<Any?, Any?>()
            EnumMap::class.java -> EnumMap<Nothing, Any?>(enumClass(keyClass, type) as Class<Nothing>) as MutableMap<Any?, Any?>
            else -> throw SerializationException("cannot create ${type.simpleName}: declare a Map, sorted map or EnumMap, or register a TypeSerializer")
        }
}

private fun enumClass(declared: Class<*>, container: Class<*>): Class<*> {
    if (!declared.isEnum) throw SerializationException("${container.simpleName} needs an enum type argument")
    return declared
}

internal class EnumSerializer(enumType: Class<*>) : TypeSerializer<Any> {
    private val typeName: String = enumType.simpleName
    private val byName: Map<String, Any> = enumType.enumConstants.associateBy { (it as Enum<*>).name }

    override fun serialize(value: Any): Any = (value as Enum<*>).name

    override fun deserialize(raw: Any): Any = byName[raw.toString()] ?: throw unknownConstant(raw.toString())

    private fun unknownConstant(text: String): SerializationException =
        SerializationException(
            reason = "expected one of ${byName.keys} but was $text",
            title = "$text is not a valid $typeName",
            label = closestMatch(text, byName.keys)?.let { "did you mean $it?" },
            help = "one of: ${byName.keys.joinToString()}",
        )
}

internal class AnySerializer(private val registry: SerializerRegistry) : TypeSerializer<Any> {
    override fun serialize(value: Any): Any {
        if (value.javaClass == Any::class.java) throw SerializationException("cannot serialize a plain Object")
        return registry.serializerOfClass(value.javaClass).serialize(value)
    }

    override fun deserialize(raw: Any): Any = raw
}
