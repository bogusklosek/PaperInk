package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.annotation.Comment
import dev.klosek.paperink.core.serialization.SerializationException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class ServerConfig : InkConfig() {
    @Comment("Listen port")
    var port: Int = 25565
    var name: String = "server"
}

private class Limits : InkConfig() {
    var maxPlayers: Int = 20
    var name: String = "server"
}

private class Secrets : InkConfig() {
    var port: Int = 1
    var password: String = ""
    var hosts: List<String> = emptyList()
}

class InkConfigTest {
    private val directory: File = Files.createTempDirectory("ink").toFile()
    private val file = File(directory, "nested/config.yml")
    private val config = InkConfig.of<ServerConfig>(file)

    @Test
    fun `save creates parent directories and load changes the same object in place`() {
        config.port = 1
        config.name = "a"
        config.save()
        config.port = 99
        config.name = "changed"

        config.load()

        assertEquals(1, config.port)
        assertEquals("a", config.name)
        assertTrue(file.readText().contains("# Listen port"))
    }

    @Test
    fun `a key that the file no longer sets goes back to its default`() {
        config.save()
        config.port = 5
        file.writeText("name: only\n")

        config.load()

        assertEquals(25565, config.port)
        assertEquals("only", config.name)
    }

    @Test
    fun `save replaces the file and leaves no temp file`() {
        config.save()
        config.port = 2
        config.save()

        config.port = 0
        config.load()
        assertEquals(2, config.port)
        assertEquals(listOf("config.yml"), file.parentFile.list()?.toList())
    }

    @Test
    fun `loadOrCreate writes the current values only when the file is missing`() {
        config.port = 7
        config.loadOrCreate()
        assertTrue(file.exists())

        config.port = 9
        config.loadOrCreate()
        assertEquals(7, config.port)
    }

    @Test
    fun `load without a file fails`() {
        assertFalse(file.exists())
        assertFailsWith<java.io.IOException> { config.load() }
    }

    @Test
    fun `type errors and syntax errors name the file and leave the object alone`() {
        file.parentFile.mkdirs()
        config.port = 3

        file.writeText("port: abc\n")
        assertTrue(assertFailsWith<SerializationException> { config.load() }.message.orEmpty().startsWith(file.path))

        file.writeText("port: [\n")
        assertTrue(assertFailsWith<SerializationException> { config.load() }.message.orEmpty().startsWith(file.path))
        assertEquals(3, config.port)
    }

    @Test
    fun `the format follows the file extension`() {
        val json = InkConfig.of<ServerConfig>(File(directory, "config.json"))
        val toml = InkConfig.of<ServerConfig>(File(directory, "config.toml"))
        json.port = 3
        toml.port = 4
        json.save()
        toml.save()

        json.port = 0
        toml.port = 0
        json.load()
        toml.load()

        assertEquals(3, json.port)
        assertEquals(4, toml.port)
        assertTrue(File(directory, "config.json").readText().startsWith("{"))
        assertTrue(File(directory, "config.toml").readText().contains("port = 4"))
    }

    @Test
    fun `migrations bring an old file up to the current version, keep a backup and rewrite the file`() {
        val versioned = InkConfig.of<ServerConfig>(file) {
            version = ConfigVersion(3)
            migrations {
                from(1) to 2 migrate { rename("server-name", "name") }
                from(2) to 3 migrate {
                    rename("net.port", "port")
                    remove("legacy")
                    this["added"] = 1
                }
            }
        }
        file.parentFile.mkdirs()
        file.writeText("server-name: old\nnet:\n  port: 99\nlegacy: x\n")

        versioned.load()

        assertEquals(99, versioned.port)
        assertEquals("old", versioned.name)
        val rewritten = file.readText()
        assertTrue(rewritten.startsWith("schema-version: 3\n"), rewritten)
        assertFalse(rewritten.contains("legacy"))
        assertEquals("server-name: old\nnet:\n  port: 99\nlegacy: x\n", File(file.parentFile, "config.yml.v1.bak").readText())
        versioned.load()
        assertEquals(99, versioned.port)
    }

    @Test
    fun `a file with a missing migration or a newer version is an error and is left alone`() {
        val versioned = InkConfig.of<ServerConfig>(file) { version = ConfigVersion(2) }
        file.parentFile.mkdirs()

        file.writeText("port: 1\n")
        assertTrue(assertFailsWith<SerializationException> { versioned.load() }.message.orEmpty().contains("no migration from version 1"))
        assertEquals("port: 1\n", file.readText())

        file.writeText("schema-version: 5\nport: 1\n")
        assertTrue(assertFailsWith<SerializationException> { versioned.load() }.message.orEmpty().contains("newer than the supported 2"))
    }

    @Test
    fun `validation rejects a bad file or value and leaves the object as it was`() {
        val limits = InkConfig.of<Limits>(file) {
            validate {
                Limits::maxPlayers mustBeIn 1..1000
                Limits::name.mustNotBeBlank()
            }
        }
        limits.maxPlayers = 10
        limits.save()

        file.writeText("maxPlayers: 0\nname: \"  \"\n")
        val error = assertFailsWith<ConfigValidationException> { limits.load() }
        assertEquals(listOf("maxPlayers must be in 1..1000 but was 0", "name must not be blank"), error.problems)
        assertEquals(10, limits.maxPlayers)

        limits.maxPlayers = 5000
        assertFailsWith<ConfigValidationException> { limits.save() }
        assertEquals("maxPlayers: 0\nname: \"  \"\n", file.readText())
    }

    @Test
    fun `onReload gets the old and the new config, but not on the first load`() {
        val seen = ArrayList<Pair<Int, Int>>()
        val reloading = InkConfig.of<ServerConfig>(file) { onReload { previous, current -> seen += previous.port to current.port } }

        reloading.port = 1
        reloading.save()
        reloading.load()
        file.writeText("port: 2\n")
        reloading.load()

        assertEquals(listOf(1 to 1, 1 to 2), seen)
    }

    @Test
    fun `a manager creates missing files from the defaults and returns the config`() {
        val configs = ConfigManager(directory)

        val registered = configs.register<ServerConfig>("manager.yml") { version = ConfigVersion(1) }

        assertEquals(25565, registered.port)
        assertTrue(File(directory, "manager.yml").readText().startsWith("schema-version: 1\n"))
    }

    @Test
    fun `read never sees a half-loaded config while another thread reloads`() {
        config.port = 1
        config.name = "1"
        config.save()
        val torn = java.util.concurrent.atomic.AtomicInteger()
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val reader = Thread {
            while (running.get()) {
                config.read { if (config.name != config.port.toString()) torn.incrementAndGet() }
            }
        }
        reader.start()

        repeat(500) { round ->
            val number = round % 2 + 1
            file.writeText("port: $number\nname: \"$number\"\n")
            config.load()
        }
        running.set(false)
        reader.join()

        assertEquals(0, torn.get())
    }

    @Test
    fun `env references are read from the environment and a save writes them back instead of the values`() {
        val secrets = InkConfig.of<Secrets>(file)
        file.parentFile.mkdirs()
        file.writeText("port: \$env(PAPERINK_TEST_PORT)\npassword: plain\nhosts:\n  - a\n  - \"jdbc://db:\$env(PAPERINK_TEST_PORT)/\$env(PAPERINK_TEST_PORT)\"\n  - \"\$\$env(PAPERINK_TEST_PORT)\"\n")

        secrets.load()
        assertEquals(25570, secrets.port)
        assertEquals(listOf("a", "jdbc://db:25570/25570", "\$env(PAPERINK_TEST_PORT)"), secrets.hosts)

        secrets.password = "changed"
        secrets.save()
        val saved = file.readText()
        assertFalse(saved.contains("25570"), saved)
        assertTrue(saved.contains("changed"), saved)
        secrets.port = 0
        secrets.load()
        assertEquals(25570, secrets.port)
        assertEquals(listOf("a", "jdbc://db:25570/25570", "\$env(PAPERINK_TEST_PORT)"), secrets.hosts)
    }

    @Test
    fun `an env reference to a variable that is not set fails the load at its key`() {
        val secrets = InkConfig.of<Secrets>(file)
        file.parentFile.mkdirs()
        file.writeText("hosts:\n  - \$env(PAPERINK_TEST_MISSING)\n")

        val error = assertFailsWith<SerializationException> { secrets.load() }

        assertEquals(listOf<Any>("hosts", 0), error.path)
        assertEquals("environment variable PAPERINK_TEST_MISSING is not set", error.reason)
    }

    @Test
    fun `a class that is not tied to a file says so`() {
        assertFailsWith<IllegalStateException> { ServerConfig().load() }
    }
}
