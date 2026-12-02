package dev.klosek.paperink.core.serialization

import dev.klosek.paperink.core.annotation.Pattern
import dev.klosek.paperink.core.annotation.Range
import dev.klosek.paperink.core.format.ConfigFormat
import dev.klosek.paperink.core.format.Json
import dev.klosek.paperink.core.format.Toml
import dev.klosek.paperink.core.format.Yaml
import java.time.Instant
import java.util.EnumMap
import java.util.EnumSet
import java.util.TreeMap
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private enum class Color { RED, GREEN }

private data class Tree(val name: String, val children: List<Tree> = emptyList())

private data class Database(val port: Int)

private data class Located(val database: Database, val ids: List<UUID>, val limits: Map<String, Int>)

private class Section2 {
    var host: String = "h"
    var tags: List<String> = listOf("x")
    private var secret: Int = 1

    @Transient
    var cache: Int = 2
    var nested: Item = Item("n")
}

private class WithVal {
    val fixed: Int = 1
}

private data class Item(val name: String, val amount: Int = 1)

@JvmInline
private value class Port(val number: Int) {
    init {
        require(number in 1..65535) { "a port is from 1 to 65535, not $number" }
    }
}

@JvmInline
private value class Server(val name: String)

// The JVM holds a non-null Duration as a long and a Server? as a String; a Duration? and a list element stay boxed.
private data class Timing(
    val timeout: Duration = 5.seconds,
    val retry: Duration? = null,
    val port: Port = Port(25565),
    val server: Server? = null,
    val delays: List<Duration> = emptyList(),
)

private class Limits {
    var timeout: Duration = 5.seconds
    var port: Port = Port(25565)
}

// Past 32 parameters Kotlin passes a second bit mask of defaults.
private data class Wide(
    val p00: Int = 0,
    val p01: Int = 1,
    val p02: Int = 2,
    val p03: Int = 3,
    val p04: Int = 4,
    val p05: Int = 5,
    val p06: Int = 6,
    val p07: Int = 7,
    val p08: Int = 8,
    val p09: Int = 9,
    val p10: Int = 10,
    val p11: Int = 11,
    val p12: Int = 12,
    val p13: Int = 13,
    val p14: Int = 14,
    val p15: Int = 15,
    val p16: Int = 16,
    val p17: Int = 17,
    val p18: Int = 18,
    val p19: Int = 19,
    val p20: Int = 20,
    val p21: Int = 21,
    val p22: Int = 22,
    val p23: Int = 23,
    val p24: Int = 24,
    val p25: Int = 25,
    val p26: Int = 26,
    val p27: Int = 27,
    val p28: Int = 28,
    val p29: Int = 29,
    val p30: Int = 30,
    val p31: Int = 31,
    val p32: Int = 32,
    val p33: Int = 33,
)

private class Guarded {
    var level: Int = 1
        set(value) {
            field = value.coerceIn(1, 10)
        }
    var owner: String = "nobody"
        private set
}

private data class Everything(
    val text: String,
    val char: Char,
    val flag: Boolean,
    val byte: Byte,
    val short: Short,
    val int: Int,
    val long: Long,
    val float: Float,
    val double: Double,
    val id: UUID,
    val color: Color,
    val nothing: String?,
    val list: List<String>,
    val set: Set<Int>,
    val nested: List<List<Int>>,
    val items: List<Item>,
    val emptyList: List<Int>,
    val byName: Map<String, Int>,
    val byInt: Map<Int, String>,
    val byId: Map<UUID, Color>,
    val byColor: Map<Color, List<Int>>,
    val deep: Map<String, Map<String, Int>>,
    val namedItems: Map<String, Item>,
    val sorted: TreeMap<String, Int>,
    val enumMap: EnumMap<Color, Int>,
    val enums: EnumSet<Color>,
    val anything: Map<String, Any>,
    val emptyMap: Map<String, Int>,
)

private val everything = Everything(
    text = "a \"b\"\n\u0001: #",
    char = 'x',
    flag = true,
    byte = -8,
    short = 300,
    int = 7,
    long = Long.MAX_VALUE,
    float = 1.5f,
    double = 1.0E10,
    id = UUID.fromString("00000000-0000-0000-0000-000000000001"),
    color = Color.GREEN,
    nothing = null,
    list = listOf("x", "y"),
    set = linkedSetOf(3, 1),
    nested = listOf(listOf(1, 2), emptyList(), listOf(3)),
    items = listOf(Item("a"), Item("b", 2)),
    emptyList = emptyList(),
    byName = mapOf("a b" to 1, "homes" to 3),
    byInt = mapOf(7 to "seven", -1 to "minus"),
    byId = mapOf(UUID.fromString("00000000-0000-0000-0000-000000000002") to Color.RED),
    byColor = mapOf(Color.RED to listOf(1), Color.GREEN to emptyList()),
    deep = mapOf("a" to mapOf("x" to 1), "b" to emptyMap()),
    namedItems = mapOf("first" to Item("a"), "second" to Item("b", 5)),
    sorted = TreeMap(mapOf("b" to 1, "a" to 2)),
    enumMap = EnumMap(mapOf(Color.RED to 1, Color.GREEN to 2)),
    enums = EnumSet.of(Color.GREEN),
    anything = mapOf("s" to "x", "b" to true, "l" to listOf("y"), "m" to mapOf("k" to "v")),
    emptyMap = emptyMap(),
)

class SerializerRegistryTest {
    private val registry = SerializerRegistry()

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T : Any> write(format: ConfigFormat, value: T): String =
        format.write(registry.serializerFor(T::class).serialize(value) as Map<String, Any?>)

    private inline fun <reified T : Any> read(format: ConfigFormat, text: String): T =
        registry.serializerFor(T::class).deserialize(format.parse(text) ?: emptyMap<String, Any?>())

    private inline fun <reified T : Any> roundTrip(format: ConfigFormat, value: T): T = read(format, write(format, value))

    @Test
    fun `every base type, list and map survives YAML, JSON and TOML`() {
        for (format in listOf(Yaml, Json, Toml)) {
            assertEquals(everything, roundTrip(format, everything), format.toString())
        }
    }

    @Test
    fun `map keys that a file stores as numbers or booleans are read from their text`() {
        data class Keys(val ints: Map<Int, String>, val strings: Map<String, Int>, val flags: Map<Boolean, Int>)

        val keys = read<Keys>(Yaml, "ints:\n  1: a\n  2: b\nstrings:\n  7: 5\nflags:\n  true: 1\n")

        assertEquals(Keys(mapOf(1 to "a", 2 to "b"), mapOf("7" to 5), mapOf(true to 1)), keys)
    }

    @Test
    fun `a map keeps the order of the file and null values where allowed`() {
        data class Holder(val values: Map<String, String?>)

        val holder = read<Holder>(Yaml, "values:\n  z: \"1\"\n  a: ~\n  m: x\n")

        assertEquals(listOf("z", "a", "m"), holder.values.keys.toList())
        assertEquals(mapOf("z" to "1", "a" to null, "m" to "x"), holder.values)
        assertEquals(holder, roundTrip(Json, holder))
    }

    @Test
    fun `a custom serializer works as a value, a list element and a map key`() {
        registry.register(
            object : TypeSerializer<Instant> {
                override fun serialize(value: Instant): Any = value.toString()

                override fun deserialize(raw: Any): Instant = Instant.parse(raw.toString())
            },
        )
        data class Events(val start: Instant, val all: List<Instant>, val labels: Map<Instant, String>)
        val start = Instant.parse("2024-05-01T10:00:00Z")
        val events = Events(start, listOf(start, start.plusSeconds(1)), mapOf(start to "go"))

        for (format in listOf(Yaml, Json, Toml)) assertEquals(events, roundTrip(format, events))
    }

    @Test
    fun `a value of type Any is written by its own class`() {
        data class Loose(val value: Any)

        val raw = registry.serializerFor(Loose::class).serialize(Loose(UUID.fromString("00000000-0000-0000-0000-000000000001")))

        assertEquals(mapOf("value" to "00000000-0000-0000-0000-000000000001"), raw)
    }

    @Test
    fun `a class may contain itself`() {
        val tree = Tree("root", listOf(Tree("a", listOf(Tree("b"))), Tree("c")))

        for (format in listOf(Yaml, Json, Toml)) assertEquals(tree, roundTrip(format, tree))
    }

    @Test
    fun `missing keys use defaults, then null, then fail`() {
        data class Config(val name: String, val port: Int = 25565, val motd: String? = null)

        assertEquals(Config("x"), read<Config>(Yaml, "name: x\n"))
        assertEquals(Config("x", motd = null), read<Config>(Yaml, "name: x\nmotd:\n"))
        assertEquals("Config: missing key 'name'", assertFailsWith<SerializationException> { read<Config>(Yaml, "") }.message)
    }

    @Test
    fun `errors say where they happened`() {
        fun failure(text: String): String? = assertFailsWith<SerializationException> { read<Located>(Yaml, text) }.message

        assertEquals("database: port: expected Int but was String", failure("database:\n  port: abc\nids: []\nlimits: {}\n"))
        assertEquals("ids: 1: invalid UUID 'nope': Invalid UUID string: nope", failure("database:\n  port: 1\nids:\n  - 00000000-0000-0000-0000-000000000001\n  - nope\nlimits: {}\n"))
        assertEquals("limits: homes: expected Int but was String", failure("database:\n  port: 1\nids: []\nlimits:\n  homes: many\n"))
        assertEquals("database: port: expected Int but was Long", failure("database:\n  port: 3000000000\nids: []\nlimits: {}\n"))
    }

    @Test
    fun `an unknown enum constant lists the options`() {
        data class Config(val color: Color)

        assertEquals("color: expected one of [RED, GREEN] but was BLUE", assertFailsWith<SerializationException> { read<Config>(Yaml, "color: BLUE") }.message)
    }

    @Test
    fun `a class without a primary constructor needs a serializer`() {
        data class Config(val file: java.io.File)

        assertFailsWith<SerializationException> { registry.serializerFor(Config::class).serialize(Config(java.io.File("x"))) }
    }

    @Test
    fun `constructor checks surface as a SerializationException`() {
        class Positive(val n: Int) {
            init {
                require(n > 0) { "n must be positive" }
            }
        }

        assertEquals("cannot create Positive: n must be positive", assertFailsWith<SerializationException> { read<Positive>(Yaml, "n: 0") }.message)
    }

    @Test
    fun `map keys that are not scalars are rejected`() {
        data class Config(val map: Map<List<Int>, Int>)

        assertFailsWith<SerializationException> { write(Yaml, Config(mapOf(listOf(1) to 1))) }
    }

    @Test
    fun `a class with a no-argument constructor maps its public var properties, in order`() {
        val serializer = registry.serializerFor(Section2::class)
        val raw = serializer.serialize(Section2())

        assertIs<Map<*, *>>(raw)
        assertEquals(listOf("host", "tags", "nested"), raw.keys.toList())

        val read = serializer.deserialize(mapOf("tags" to listOf("a", "b"), "nested" to mapOf("name" to "z")))
        assertEquals("h", read.host)
        assertEquals(listOf("a", "b"), read.tags)
        assertEquals(Item("z"), read.nested)
    }

    @Test
    fun `a public val in such a class is an error instead of being silently skipped`() {
        val message = assertFailsWith<SerializationException> { registry.serializerFor(WithVal::class).serialize(WithVal()) }.message

        assertEquals("WithVal.fixed must be a var, or private or @Transient to stay out of the file", message)
    }

    @Test
    fun `defaults fill missing parameters past the 32nd`() {
        val wide = read<Wide>(Yaml, "p01: 100\np33: 300\n")

        assertEquals(Wide(p01 = 100, p33 = 300), wide)
        assertEquals(32, wide.p32)
    }

    @Test
    fun `loading goes through custom setters and fills a var with a private setter`() {
        val read = registry.serializerFor(Guarded::class).deserialize(mapOf("level" to 99, "owner" to "me"))

        assertEquals(10, read.level)
        assertEquals("me", read.owner)
    }

    @Test
    fun `@Range and @Pattern reject a value read from a file or written to one`() {
        data class Limits(
            @Range(min = 1, max = 10) val level: Int = 1,
            @Range(min = 0, max = 1) val chance: Double = 0.5,
            @Range(min = 0) val coins: Long = 0,
            @Pattern("[a-z]+") val name: String = "a",
        )

        fun failure(text: String): String = assertFailsWith<SerializationException> { read<Limits>(Yaml, text) }.message

        assertEquals(Limits(level = 10, chance = 1.0, name = "abc"), read<Limits>(Yaml, "level: 10\nchance: 1\nname: abc\n"))
        assertEquals("level: must be from 1 to 10 but was 11", failure("level: 11"))
        assertEquals("chance: must be from 0 to 1 but was 1.5", failure("chance: 1.5"))
        assertEquals("coins: must be at least 0 but was -1", failure("coins: -1"))
        assertEquals("name: must match [a-z]+ but was 'Abc'", failure("name: Abc"))
        assertEquals("level: must be from 1 to 10 but was 0", assertFailsWith<SerializationException> { write(Yaml, Limits(level = 0)) }.message)
    }

    @Test
    fun `@Range on a property that is not a number is an error`() {
        data class Wrong(@Range(max = 3) val name: String)

        val message = assertFailsWith<SerializationException> { registry.serializerFor(Wrong::class).serialize(Wrong("a")) }.message

        assertEquals("Wrong.name: @Range fits only numbers, not String", message)
    }

    @Test
    fun `a @Transient constructor property is not written and takes its default on read`() {
        data class Cached(val name: String, @Transient val hits: Int = 5)

        data class NoDefault(@Transient val hits: Int)

        val serializer = registry.serializerFor(Cached::class)
        assertEquals(mapOf<String, Any?>("name" to "a"), serializer.serialize(Cached("a", hits = 9)))
        assertEquals(Cached("b"), serializer.deserialize(mapOf("name" to "b", "hits" to 1)))
        val message = assertFailsWith<SerializationException> { registry.serializerFor(NoDefault::class).deserialize(emptyMap<String, Any?>()) }.message
        assertEquals("NoDefault.hits is @Transient, so it needs a default value", message)
    }

    @Test
    fun `a value class is written as the value it wraps and a Duration as text, boxed or not`() {
        val timing = Timing(timeout = 90.seconds, retry = 3.seconds, port = Port(80), server = Server("lobby"), delays = listOf(1.minutes, 500.milliseconds))

        assertEquals(
            mapOf("timeout" to "1m 30s", "retry" to "3s", "port" to 80, "server" to "lobby", "delays" to listOf("1m", "500ms")),
            registry.serializerFor(Timing::class).serialize(timing),
        )
        for (format in listOf(Yaml, Json, Toml)) assertEquals(expected = timing, actual = roundTrip(format, timing), message = format.toString())
        assertEquals(Timing(timeout = 2.minutes, server = Server("hub")), read<Timing>(Yaml, "timeout: 2m\nserver: hub\n"))
        val limits = registry.serializerFor(Limits::class).deserialize(mapOf("timeout" to "1h", "port" to 8080))
        assertEquals(1.hours, limits.timeout)
        assertEquals(Port(8080), limits.port)
    }

    @Test
    fun `a value class read from a file passes its init checks, and a Duration needs a unit`() {
        fun failure(text: String): String? = assertFailsWith<SerializationException> { read<Timing>(Yaml, text) }.message

        assertEquals("port: a port is from 1 to 65535, not 0", failure("port: 0"))
        assertEquals("timeout: expected Duration but was Integer", failure("timeout: 30"))
    }

    @Test
    fun `the raw tree of an object is a Section that keeps its entries in order`() {
        val raw = registry.serializerFor(Item::class).serialize(Item("a", 2))

        assertIs<Section>(raw)
        assertEquals(listOf("name", "amount"), raw.keys.toList())
    }
}
