package dev.klosek.paperink.core.serialization

/** A key in a file that no property reads. [known] are the keys its section does read, for a "did you mean". */
internal class UnknownKey(val path: List<Any>, val known: Set<String>)

/** Every key of [raw] that [serializer] skips. Only Kotlin classes have a fixed set of keys; a map takes any key. */
internal fun unknownKeys(serializer: TypeSerializer<Any>, raw: Any?): List<UnknownKey> {
    val found = ArrayList<UnknownKey>()
    collectUnknownKeys(serializer = serializer, raw = raw, path = ArrayList(), found = found)
    return found
}

private fun collectUnknownKeys(serializer: TypeSerializer<Any>, raw: Any?, path: MutableList<Any>, found: MutableList<UnknownKey>) {
    when (serializer) {
        is ObjectSerializer -> (raw as? Map<*, *>)?.forEach { (key, value) ->
            path.inside(key.toString()) {
                val slot = serializer.slotOfKey(key.toString())
                if (slot == null) {
                    found += UnknownKey(path = path.toList(), known = serializer.keys)
                } else {
                    collectUnknownKeys(serializer = slot.serializer, raw = value, path = path, found = found)
                }
            }
        }
        is CollectionSerializer -> (raw as? Collection<*>)?.forEachIndexed { index, item ->
            path.inside(index) { collectUnknownKeys(serializer = serializer.element.serializer, raw = item, path = path, found = found) }
        }
        is MapSerializer -> (raw as? Map<*, *>)?.forEach { (key, value) ->
            path.inside(key.toString()) { collectUnknownKeys(serializer = serializer.valueSlot.serializer, raw = value, path = path, found = found) }
        }
        else -> {}
    }
}

private inline fun MutableList<Any>.inside(key: Any, block: () -> Unit) {
    add(key)
    block()
    removeAt(lastIndex)
}
