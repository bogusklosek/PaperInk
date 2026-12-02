package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.serialization.SerializerRegistry
import org.slf4j.Logger
import java.io.File

/**
 * Creates the config files of one folder, which share [serializers]. Register your own serializers before the configs.
 * Reports go to [logger], or to the SLF4J logger "PaperInk" when it is null; on Paper pass `plugin.slf4jLogger`.
 */
class ConfigManager(
    val folder: File,
    val serializers: SerializerRegistry = SerializerRegistry(),
    val logger: Logger? = null,
) {
    /** Loads `folder/fileName`, or writes it with every default value when it does not exist yet. */
    inline fun <reified T : InkConfig> register(fileName: String, noinline configure: ConfigSettings<T>.() -> Unit = {}): T =
        InkConfig.of<T>(file = File(folder, fileName), registry = serializers, logger = logger, configure = configure).also { it.loadOrCreate() }
}
