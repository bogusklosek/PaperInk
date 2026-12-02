package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.serialization.ObjectSerializer
import dev.klosek.paperink.core.serialization.SerializationException
import dev.klosek.paperink.core.serialization.SerializerRegistry
import org.slf4j.Logger
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.reflect.KClass

/**
 * Base class of a config: a plain object whose `var` properties are the file's keys. It needs a constructor that
 * takes nothing; private and `@Transient` properties stay out of the file. `@Range` and `@Pattern` limit what a key
 * accepts. `$env(NAME)` in a text value of the file, alone or inside text like `jdbc://$env(HOST):3306`, is
 * replaced with the environment variable NAME, and a save keeps the text as written. `$$env(NAME)` stays a literal
 * `$env(NAME)`.
 * ```kotlin
 * class ServerConfig : InkConfig() {
 *     @Comment("Listen port")
 *     @Range(min = 1, max = 65535)
 *     var port: Int = 25565
 * }
 * ```
 * [load] changes the object itself, property by property. Use [read] to see several properties from one version.
 * A nested section is replaced as a whole, so read it through the config instead of keeping it.
 */
abstract class InkConfig {
    private var storage: ConfigStorage? = null
    private var isLoaded = false
    private val lock = ReentrantReadWriteLock()

    /** Runs [block] while no [load] is changing the properties. Do not call [load] inside it. */
    fun <R> read(block: () -> R): R = lock.read(block)

    /** Reads the file into this object; call it again to reload. If anything fails, this object stays as it was. */
    @Synchronized
    fun load() {
        val storage = attached()
        val loaded = storage.read(isReload = isLoaded)
        val previous = if (isLoaded && storage.settings.reloadListeners.isNotEmpty()) storage.snapshot(this) else null
        lock.write { storage.serializer.copy(from = loaded, into = this) }
        isLoaded = true
        if (previous != null) storage.settings.reloadListeners.forEach { it(previous, this) }
    }

    /** Writes the whole file from this object, so unknown keys and hand-written comments in the file are dropped. */
    @Synchronized
    fun save() {
        attached().write(this)
        isLoaded = true
    }

    @Synchronized
    fun loadOrCreate() {
        val storage = attached()
        if (storage.exists()) {
            load()
        } else {
            storage.create(this)
            isLoaded = true
        }
    }

    private fun attached(): ConfigStorage =
        checkNotNull(storage) { "${this::class.simpleName} has no file: create it with ConfigManager.register or InkConfig.of" }

    companion object {
        /**
         * Creates the config with its default values, tied to [file]. It reads nothing: call [loadOrCreate] or [load].
         * Reports go to [logger], or to the SLF4J logger "PaperInk" when it is null; on Paper pass `plugin.slF4JLogger`.
         */
        inline fun <reified T : InkConfig> of(
            file: File,
            registry: SerializerRegistry = SerializerRegistry(),
            logger: Logger? = null,
            noinline configure: ConfigSettings<T>.() -> Unit = {},
        ): T = create(file = file, type = T::class, registry = registry, logger = logger, configure = configure)

        @PublishedApi
        @Suppress("UNCHECKED_CAST")
        internal fun <T : InkConfig> create(
            file: File,
            type: KClass<T>,
            registry: SerializerRegistry,
            logger: Logger?,
            configure: ConfigSettings<T>.() -> Unit,
        ): T {
            val serializer = ObjectSerializer(type.java, registry)
            if (!serializer.usesProperties) {
                throw SerializationException("${type.simpleName} must have a constructor that takes nothing, and var properties for the file's keys")
            }
            val settings = ConfigSettings<T>(file.name).apply(configure)
            val config = serializer.newInstance() as T
            config.storage = ConfigStorage(
                file = file,
                serializer = serializer,
                settings = settings as ConfigSettings<InkConfig>,
                log = ConfigLog(file = file, format = settings.format, custom = logger),
            )
            return config
        }
    }
}
