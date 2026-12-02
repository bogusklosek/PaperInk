package dev.klosek.paperink.core.serialization

import dev.klosek.paperink.core.annotation.Comment
import dev.klosek.paperink.core.annotation.Header
import dev.klosek.paperink.core.format.Json
import dev.klosek.paperink.core.format.Toml
import dev.klosek.paperink.core.format.Yaml
import dev.klosek.paperink.core.format.YamlLoader
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import org.yaml.snakeyaml.Yaml as SnakeYaml

@Header("Server settings")
private data class Settings(
    @Comment("Listen port\nin 1..65535")
    val port: Int = 25565,
    val motd: String? = null,
    val database: Db = Db(),
    val admins: List<Admin> = listOf(Admin("root", 1), Admin("guest", 2)),
    val matrix: List<List<Int>> = listOf(listOf(1, 2), listOf(3)),
    val limits: Map<String, Int> = mapOf("homes" to 3, "a b" to 1),
)

private data class Db(val host: String = "localhost", val tags: List<String> = listOf("x"))

private data class Admin(val name: String, val level: Int)

class FormatsTest {
    @Suppress("UNCHECKED_CAST")
    private val tree = SerializerRegistry().serializerFor(Settings::class).serialize(Settings()) as Map<String, Any?>

    @Test
    fun `YAML writes comments, nested blocks and list items`() {
        assertEquals(
            """
            # Server settings

            # Listen port
            # in 1..65535
            port: 25565
            motd: null
            database:
              host: localhost
              tags:
                - x
            admins:
              - name: root
                level: 1
              - name: guest
                level: 2
            matrix:
              - - 1
                - 2
              - - 3
            limits:
              homes: 3
              a b: 1

            """.trimIndent(),
            Yaml.write(tree),
        )
    }

    @Test
    fun `TOML writes pairs before tables, arrays of tables last, and leaves nulls out`() {
        assertEquals(
            """
            # Server settings

            # Listen port
            # in 1..65535
            port = 25565
            matrix = [[1, 2], [3]]

            [database]
            host = "localhost"
            tags = ["x"]

            [[admins]]
            name = "root"
            level = 1

            [[admins]]
            name = "guest"
            level = 2

            [limits]
            homes = 3
            "a b" = 1

            """.trimIndent(),
            Toml.write(tree),
        )
    }

    @Test
    fun `JSON is pretty-printed and has no comments`() {
        assertEquals(
            "{\n  \"a\": 1,\n  \"list\": [\n    {\n      \"ok\": false\n    }\n  ],\n  \"empty\": {},\n  \"none\": null\n}\n",
            Json.write(mapOf("a" to 1, "list" to listOf(mapOf("ok" to false)), "empty" to emptyMap<String, Any>(), "none" to null)),
        )
    }

    @Test
    fun `JSON reads standard text, numbers of every size included`() {
        val parsed = Json.parse(""" {"a": [1, -2.5e2, 12345678901, 123456789012345678901234567890, true, null, "\u00e9\/\t"], "b": {} } """)

        assertEquals(
            mapOf("a" to listOf(1, -250.0, 12345678901L, BigInteger("123456789012345678901234567890"), true, null, "é/\t"), "b" to emptyMap<String, Any>()),
            parsed,
        )
    }

    @Test
    fun `malformed JSON names the position`() {
        assertEquals("invalid JSON: expected ':' but was '1' at line 2, column 7", assertFailsWith<SerializationException> { Json.parse("{\n  \"a\" 1}") }.message)
        assertEquals("invalid JSON: unexpected 'x' at line 1, column 9", assertFailsWith<SerializationException> { Json.parse("{\"a\":1} x") }.message)
        assertFailsWith<SerializationException> { Json.parse("") }
        assertFailsWith<SerializationException> { Json.parse("""{"a": "unterminated""") }
        assertFailsWith<SerializationException> { Json.parse("[".repeat(500)) }
    }

    @Test
    fun `TOML reads dates as text and numbers as Long`() {
        val parsed = Toml.parse("day = 2024-05-01\nbig = 9_000_000_000\nlist = [1, 2]\n[t]\nx = 0xFF\n")

        assertEquals(mapOf("day" to "2024-05-01", "big" to 9_000_000_000L, "list" to listOf(1L, 2L), "t" to mapOf("x" to 255L)), parsed)
    }

    @Test
    fun `values a format cannot hold are errors`() {
        assertFailsWith<SerializationException> { Json.write(mapOf("a" to Double.NaN)) }
        assertFailsWith<SerializationException> { Json.write(mapOf("a" to listOf(1.0, Double.NEGATIVE_INFINITY))) }
        assertFailsWith<SerializationException> { Toml.write(mapOf("a" to listOf(1, null))) }
        assertFailsWith<SerializationException> { Toml.write(mapOf("a" to BigInteger.TWO.pow(70))) }
        assertFailsWith<SerializationException> { Yaml.write(mapOf("a" to Any())) }
        assertFailsWith<SerializationException> { Toml.parse("a = ") }
        assertEquals("a = nan\nb = -inf\n", Toml.write(mapOf("a" to Double.NaN, "b" to Double.NEGATIVE_INFINITY)))
    }

    @Test
    fun `YAML reads plain data without SnakeYAML's loader and gets the same values`() {
        // Plain SnakeYAML reads dates as Dates, so these documents have none.
        val snakeYaml = SnakeYaml(SafeConstructor(LoaderOptions()))
        val documents = listOf(
            """
            ints: [0x1F, 1_000, 012, 1:30, -0b101, 12345678901, 123456789012345678901234]
            floats: [.inf, -.Inf, .NaN, 1.5e3, 1:30.5]
            bools: [yes, No, on, OFF]
            nulls: [~, null]
            empty:
            text: ['123', "true", plain words, "tab\there", ! 12]
            1: int key
            ~: null key
            nested:
              list:
                - a: 1
                - [x, {y: z}]
              none: []
            """.trimIndent(),
            "- 1\n- two\n",
            "just text",
            "# only a comment\n",
        )

        for (document in documents) assertEquals(snakeYaml.load<Any?>(document), YamlLoader().loadPlainData(document), document)
        assertEquals(mapOf("day" to "2024-05-01"), Yaml.parse("day: 2024-05-01"))
    }

    @Test
    fun `YAML leaves aliases, merge keys, tags, duplicate and complex keys and errors to SnakeYAML's loader`() {
        val snakeYaml = SnakeYaml(SafeConstructor(LoaderOptions()))
        val documents = listOf(
            "a: &x [1]\nb: *x\n",
            "base: &b {x: 1}\nchild:\n  <<: *b\n  y: 2\n",
            "a: !!str 123\n",
            "a: 1\nb: 2\na: 3\n",
            "? [a, b]\n: c\n",
        )

        for (document in documents) {
            assertFails(document) { YamlLoader().loadPlainData(document) }
            assertEquals(snakeYaml.load<Any?>(document), Yaml.parse(document), document)
        }
        assertFailsWith<SerializationException> { Yaml.parse("a: 1\n---\nb: 2\n") }
        assertFailsWith<SerializationException> { Yaml.parse("a: [1, 2\n") }
    }

    @Test
    fun `YAML keeps numbers readable as numbers and quotes text that looks like one`() {
        val text = Yaml.write(mapOf("big" to 1.0E10, "small" to 1.0E-5, "yes" to "yes", "n" to "12", "nan" to Double.NaN))

        assertEquals(mapOf("big" to 1.0E10, "small" to 1.0E-5, "yes" to "yes", "n" to "12", "nan" to Double.NaN).toString(), Yaml.parse(text).toString())
    }
}
