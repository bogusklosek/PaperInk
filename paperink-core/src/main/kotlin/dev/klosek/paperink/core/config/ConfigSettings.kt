package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.format.ConfigFormat
import dev.klosek.paperink.core.format.formatFor

class ConfigSettings<T : InkConfig> internal constructor(fileName: String) {
    /** Follows the file extension by default: .json, .toml, YAML otherwise. */
    var format: ConfigFormat = formatFor(fileName)

    /** Stored in the file as `schema-version`; without it nothing is migrated. A migrated file is kept as `name.vN.bak`. */
    var version: ConfigVersion? = null

    internal val migrationSteps = Migrations()
    internal val validation = Validation<T>()
    internal val reloadListeners = ArrayList<(T, T) -> Unit>()

    fun migrations(block: Migrations.() -> Unit) {
        migrationSteps.block()
    }

    fun validate(block: Validation<T>.() -> Unit) {
        validation.block()
    }

    /** Runs after each reload with a copy of the config as it was, and the reloaded config. */
    fun onReload(listener: (previous: T, current: T) -> Unit) {
        reloadListeners += listener
    }
}
