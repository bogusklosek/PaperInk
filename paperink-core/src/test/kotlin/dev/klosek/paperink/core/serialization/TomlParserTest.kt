package dev.klosek.paperink.core.serialization

import dev.klosek.paperink.core.format.Toml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TomlParserTest {
    @Test
    fun `reads every kind of string`() {
        val text = "basic = \"tab\\tquote\\\" \\u00e9 \\U0001F600\"\n" +
            "literal = 'C:\\path\\'\n" +
            "multi = \"\"\"\none\ntwo \\\n    three\"\"\"\"\"\n" +
            "raw = '''\nno \\escape'''\n"

        assertEquals(
            mapOf("basic" to "tab\tquote\" é \uD83D\uDE00", "literal" to "C:\\path\\", "multi" to "one\ntwo three\"\"", "raw" to "no \\escape"),
            Toml.parse(text),
        )
    }

    @Test
    fun `reads numbers, booleans and dates`() {
        val text = "a = +1_000\nb = 0o17\nc = 0b101\nd = 6.02e+23\ne = -inf\nf = false\n" +
            "g = 1979-05-27 07:32:00.5-07:00\nh = 07:32:00\ni = 1979-05-27T07:32:00\n"

        assertEquals(
            mapOf(
                "a" to 1000L,
                "b" to 15L,
                "c" to 5L,
                "d" to 6.02e23,
                "e" to Double.NEGATIVE_INFINITY,
                "f" to false,
                "g" to "1979-05-27T07:32:00.500-07:00",
                "h" to "07:32",
                "i" to "1979-05-27T07:32",
            ),
            Toml.parse(text),
        )
    }

    @Test
    fun `builds tables from headers, dotted keys, inline tables and arrays of tables`() {
        val text = """
            # top
            site."google.com" = true
            point = { x = 1, y.z = 2 }
            list = [
              1, # one
              2,
            ]

            [a.b]
            c = 1

            [a]
            d = 2

            [[items]]
            name = "x"
            [items.part]
            n = 1

            [[items]]
            name = "y"
        """.trimIndent()

        assertEquals(
            mapOf(
                "site" to mapOf("google.com" to true),
                "point" to mapOf("x" to 1L, "y" to mapOf("z" to 2L)),
                "list" to listOf(1L, 2L),
                "a" to mapOf("b" to mapOf("c" to 1L), "d" to 2L),
                "items" to listOf(mapOf("name" to "x", "part" to mapOf("n" to 1L)), mapOf("name" to "y")),
            ),
            Toml.parse(text),
        )
    }

    @Test
    fun `rejects what TOML forbids`() {
        val invalid = listOf(
            "a = 1\na = 2",
            "[a]\n[a]",
            "[a]\nb.c = 1\n[a.b]",
            "a = { b = 1 }\n[a.c]",
            "a = [1]\n[[a]]",
            "a = 01",
            "a = 1__0",
            "a = 9_223_372_036_854_775_808",
            "a = \"open",
            "a = \"\\q\"",
            "a = 1 b = 2",
            "a = { b = 1,\n c = 2 }",
            "a = 07:32",
            "= 1",
        )

        for (text in invalid) assertFailsWith<SerializationException>(text) { Toml.parse(text) }
    }

    @Test
    fun `an error names the line`() {
        assertEquals("invalid TOML: duplicate key 'port' at line 3, column 1", assertFailsWith<SerializationException> { Toml.parse("port = 1\n\nport = 2") }.message)
    }
}
