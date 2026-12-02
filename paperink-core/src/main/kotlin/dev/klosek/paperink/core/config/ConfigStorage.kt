package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.serialization.ObjectSerializer
import dev.klosek.paperink.core.serialization.Section
import dev.klosek.paperink.core.serialization.SerializationException
import dev.klosek.paperink.core.serialization.unknownKeys
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

internal const val VERSION_KEY = "schema-version"

internal class ConfigStorage(
    private val file: File,
    val serializer: ObjectSerializer,
    val settings: ConfigSettings<InkConfig>,
    private val log: ConfigLog,
) {
    // The `$env(...)` values of the file last loaded, by path; a save writes them back instead of the variables' text.
    private var environmentReferences: Map<List<Any>, String> = emptyMap()

    fun exists(): Boolean = file.exists()

    /** [isReload] only changes what the error report says: on a reload the config keeps its values. */
    fun read(isReload: Boolean): InkConfig {
        var text: String? = null
        try {
            // Not readText(): its Reader decodes ~4x slower on first use. Malformed bytes are replaced the same way.
            text = String(Files.readAllBytes(file.toPath()), Charsets.UTF_8)
            return readText(text)
        } catch (e: Exception) {
            if (!isFileProblem(e)) throw e
            if (e is SerializationException) e.source = file.path
            log.loadFailed(error = e, text = text, isReload = isReload)
            throw e
        }
    }

    fun write(config: InkConfig) {
        try {
            settings.validation.verify(config, file.path)
            persist(config = config, references = environmentReferences)
        } catch (e: Exception) {
            if (!isFileProblem(e)) throw e
            if (e is SerializationException) e.source = file.path
            log.saveFailed(e)
            throw e
        }
    }

    /** Writes a file that does not exist yet. */
    fun create(config: InkConfig) {
        write(config)
        log.created()
    }

    fun snapshot(config: InkConfig): InkConfig =
        (serializer.newInstance() as InkConfig).also { serializer.copy(from = config, into = it) }

    // A problem with the file or its contents, which the server admin can fix; anything else is a bug and goes up as it is.
    private fun isFileProblem(e: Exception): Boolean = e is SerializationException || e is ConfigValidationException || e is IOException

    private fun readText(text: String): InkConfig {
        val raw = parseRoot(text)
        val migrated = migrate(raw)
        val references = resolveEnvironment(raw)
        val loaded = serializer.deserialize(raw) as InkConfig
        settings.validation.verify(loaded, file.path)
        val unknown = unknownKeys(serializer, raw).filter { it.path.singleOrNull() != VERSION_KEY }
        var keysSource = file
        if (migrated != null) {
            val backup = file.resolveSibling("${file.name}.v${migrated.first}.bak")
            Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            persist(config = loaded, references = references)
            log.migrated(versions = migrated, backup = backup)
            keysSource = backup
        }
        if (unknown.isNotEmpty()) log.unknownKeys(keys = unknown, text = text, source = keysSource)
        environmentReferences = references
        return loaded
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseRoot(text: String): MutableMap<String, Any?> {
        val parsed = settings.format.parse(text) ?: return LinkedHashMap()
        return parsed as? MutableMap<String, Any?>
            ?: throw SerializationException(
                reason = "expected a map at the top level but was ${parsed.javaClass.simpleName}",
                title = "the file must hold keys and values at the top, not ${if (parsed is List<*>) "a list" else "a single value"}",
            )
    }

    /** Returns the versions the file was migrated across, or null if it was already current. */
    private fun migrate(raw: MutableMap<String, Any?>): IntRange? {
        val target = settings.version?.number ?: return null
        val found = (raw[VERSION_KEY] as? Number)?.toInt() ?: 1
        if (found > target) throw newerVersion(found = found, target = target)
        if (found == target) return null
        settings.migrationSteps.apply(raw, from = found, to = target)
        raw[VERSION_KEY] = target
        return found..target
    }

    private fun newerVersion(found: Int, target: Int): SerializationException =
        SerializationException(
            reason = "the file is version $found, newer than the supported $target",
            title = "schema version $found is newer than $target, the newest this plugin reads",
            label = "newer than $target",
            help = "update the plugin, or put back an older copy of ${file.name}",
        ).apply { prependKey(VERSION_KEY) }

    private fun persist(config: InkConfig, references: Map<List<Any>, String>) {
        val tree = withVersion(serializer.serialize(config))
        restoreEnvironment(tree = tree, references = references)
        val text = settings.format.write(tree)
        file.absoluteFile.parentFile.mkdirs()
        // Written beside the target, then moved over it: a crash never leaves a half-written config.
        val temp = file.resolveSibling("${file.name}.tmp").toPath()
        try {
            Files.writeString(temp, text)
            replace(temp, file.toPath())
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    // The version goes first in the file, so it is the first thing a person sees.
    @Suppress("UNCHECKED_CAST")
    private fun withVersion(serialized: Any): Map<String, Any?> {
        val tree = serialized as Map<String, Any?>
        val version = settings.version ?: return tree
        val section = tree as? Section
        return Section(header = section?.header, comments = section?.comments.orEmpty()).also {
            it[VERSION_KEY] = version.number
            it.putAll(tree)
        }
    }

    private fun replace(temp: Path, target: Path) {
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
