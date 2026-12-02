package dev.klosek.paperink.core.serialization

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class Typed(val nested: Map<String, List<Int?>>?, val star: List<*>) {
    @get:JvmName("readRenamed")
    var renamed: String = "r"
    private var secret: Int = 1
}

// The parameter only shares its name with the property, so the constructor takes a wider type than the field.
private class Names(names: Collection<String>) {
    val names: List<String> = names.toList()
}

class KotlinMembersTest {
    @Test
    fun `metadata gives nullability at every level, star projections and renamed accessors`() {
        val properties = storedProperties(Typed::class.java).associateBy { it.name }
        val nested = properties.getValue("nested").type
        val renamed = properties.getValue("renamed")
        val typed = Typed(nested = null, star = listOf(1))

        assertEquals(listOf("nested", "star", "renamed", "secret"), properties.keys.toList())
        assertEquals(
            listOf(true, false, false, true),
            listOf(nested.isNullable, nested.argument(0).isNullable, nested.argument(1).isNullable, nested.argument(1).argument(0).isNullable),
        )
        assertEquals(DeclaredType.of(Any::class.java), properties.getValue("star").type.argument(0))
        renamed.set(typed, "changed")
        assertEquals("changed", renamed.get(typed))
        assertTrue(properties.getValue("secret").isPrivate)
    }

    @Test
    fun `a constructor parameter that only shares its name with a property still finds the constructor`() {
        val constructor = checkNotNull(primaryConstructor(Names::class.java)) { "Names has a primary constructor" }

        assertEquals(listOf("a"), (constructor.call(arrayOf(setOf("a")), BooleanArray(1)) as Names).names)
    }
}
