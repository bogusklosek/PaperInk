package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.format.Yaml
import dev.klosek.paperink.core.serialization.SerializationException
import org.slf4j.Logger
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private enum class Mode { SURVIVAL, CREATIVE }

private data class Database(val host: String = "localhost", val port: Int = 3306)

private class ReportedConfig : InkConfig() {
    var mode: Mode = Mode.SURVIVAL
    var database: Database = Database()
}

private val ANSI = Regex("\u001B\\[[0-9;]*m")

// What PaperInk logs at INFO, WARN and ERROR, without colors.
private class RecordingLogger {
    val events = ArrayList<String>()
    val logger: Logger = Proxy.newProxyInstance(Logger::class.java.classLoader, arrayOf(Logger::class.java)) { _, method, args ->
        if (method.name in setOf("info", "warn", "error") && args?.size == 1) {
            events += "${method.name.uppercase()} ${args[0].toString().replace(ANSI, "")}"
        }
        if (method.returnType == Boolean::class.javaPrimitiveType) false else null
    } as Logger
}

class ConfigLogTest {
    private val directory: File = Files.createTempDirectory("ink").toFile()
    private val recorder = RecordingLogger()

    private fun configIn(file: File): ReportedConfig = InkConfig.of<ReportedConfig>(file = file, logger = recorder.logger)

    @Test
    fun `a wrong value is reported with its line and a caret under it`() {
        val file = File(directory, "config.yml")
        file.writeText("mode: SURVIVAL\ndatabase:\n  host: localhost\n  port: 25565a\n")

        assertFailsWith<SerializationException> { configIn(file).load() }

        val expected = """
            ERROR config.yml was not loaded: wrong value at database.port
            error: expected a whole number, found 25565a
             --> ${file.path}:4:9
              |
            3 |   host: localhost
            4 |   port: 25565a
              |         ^^^^^^ not a whole number
              |
              = help: use digits only
              = note: the file was not changed
        """.trimIndent()
        assertEquals(listOf(expected), recorder.events)
    }

    @Test
    fun `a missing comma in JSON is pointed at right after the value`() {
        val file = File(directory, "ranks.json")
        file.writeText("{\n  \"mode\": \"SURVIVAL\",\n  \"database\": {}\n}\n")
        val config = configIn(file).apply { load() }
        file.writeText("{\n  \"mode\": \"CREATIVE\"\n  \"database\": {}\n}\n")

        val error = assertFailsWith<SerializationException> { config.load() }

        assertEquals("${file.path}: invalid JSON: missing comma at line 2, column 21", error.message)
        val expected = """
            ERROR ranks.json was not reloaded: invalid JSON on line 2
            error: missing comma
             --> ${file.path}:2:21
              |
            1 | {
            2 |   "mode": "CREATIVE"
              |                     ^ a comma goes here
            3 |   "database": {}
              |
              = help: end the line with a comma
              = note: kept the values from before the reload; the file was not changed
        """.trimIndent()
        assertEquals(listOf(expected), recorder.events)
    }

    @Test
    fun `unknown keys are a warning with a guess at the key that was meant`() {
        val file = File(directory, "config.toml")
        file.writeText("mdoe = \"CREATIVE\"\n\n[database]\nport = 1\nhots = \"db\"\n")

        val config = configIn(file).apply { load() }

        assertEquals(Mode.SURVIVAL, config.mode)
        val expected = """
            WARN config.toml: unknown keys mdoe, database.hots were ignored
            warning: unknown key mdoe
             --> ${file.path}:1:1
              |
            1 | mdoe = "CREATIVE"
              | ^^^^ not a setting of this config
              |
              = help: did you mean mode?
            warning: unknown key database.hots
             --> ${file.path}:5:1
              |
            4 | port = 1
            5 | hots = "db"
              | ^^^^ not a setting of this config
              |
              = help: did you mean host?
              = note: the next save removes this key and everything under it
        """.trimIndent()
        assertEquals(listOf(expected), recorder.events)
    }

    @Test
    fun `a new file and a wrong enum constant are reported in plain words`() {
        val file = File(directory, "modes.yml")
        configIn(file).loadOrCreate()
        file.writeText("mode: SURVIVLE\n")

        assertFailsWith<SerializationException> { configIn(file).load() }

        assertEquals("INFO + modes.yml created with default values", recorder.events[0])
        val expected = """
            ERROR modes.yml was not loaded: wrong value at mode
            error: SURVIVLE is not a valid Mode
             --> ${file.path}:1:7
              |
            1 | mode: SURVIVLE
              |       ^^^^^^^^ did you mean SURVIVAL?
              |
              = help: one of: SURVIVAL, CREATIVE
              = note: the file was not changed
        """.trimIndent()
        assertEquals(expected, recorder.events[1])
    }

    @Test
    fun `a tab in YAML indentation is named as such`() {
        val error = assertFailsWith<SerializationException> { Yaml.parse("database:\n\thost: x\n") }

        assertEquals("tab used for indentation", error.title)
        assertEquals(2 to 1, error.line to error.column)
    }
}
