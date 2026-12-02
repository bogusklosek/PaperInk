package dev.klosek.paperink.core.config

import dev.klosek.paperink.core.format.ConfigFormat
import dev.klosek.paperink.core.format.Json
import dev.klosek.paperink.core.format.Span
import dev.klosek.paperink.core.format.Toml
import dev.klosek.paperink.core.format.Yaml
import dev.klosek.paperink.core.format.locate
import dev.klosek.paperink.core.report.Diagnostic
import dev.klosek.paperink.core.report.Paint
import dev.klosek.paperink.core.report.Severity
import dev.klosek.paperink.core.report.render
import dev.klosek.paperink.core.serialization.SerializationException
import dev.klosek.paperink.core.serialization.UnknownKey
import dev.klosek.paperink.core.serialization.closestMatch
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException

/**
 * What PaperInk tells a server admin about one config file: that it was created or migrated, which keys it ignored,
 * and why a load or a save failed, as one event each. The first line of an event stands on its own; the lines after
 * it show where and what to do. Exceptions go to DEBUG: a broken file is not a bug, so it gets no stack trace.
 */
internal class ConfigLog(
    private val file: File,
    private val format: ConfigFormat,
    custom: Logger?,
) {
    // Resolved on the first event, so a config that loads cleanly never starts SLF4J.
    private val logger: Logger by lazy { custom ?: LoggerFactory.getLogger("PaperInk") }
    private val paint: Paint by lazy { Paint.fromEnvironment() }

    fun created() {
        logger.info("${paint.boldGreen("+")} ${paint.cyan(file.name)} created with default values")
    }

    fun migrated(versions: IntRange, backup: File) {
        logger.info("${paint.boldMagenta("↑")} ${paint.cyan(file.name)} migrated v${versions.first} → v${versions.last} ${paint.gray("· backup: ${backup.name}")}")
    }

    /** [source] is the file that holds the keys: the backup, once a migration rewrote the file without them. */
    fun unknownKeys(keys: List<UnknownKey>, text: String, source: File) {
        val names = keys.map { pathText(it.path) }
        val head = if (keys.size == 1) "unknown key ${names[0]} was ignored" else "unknown keys ${names.joinToString()} were ignored"
        val note = if (source == file) "the next save removes this key and everything under it" else "the migration removed it; ${source.name} still has it"
        val diagnostics = keys.mapIndexed { index, key ->
            Diagnostic(
                severity = Severity.WARNING,
                title = "unknown key ${names[index]}",
                location = source.path,
                text = text,
                span = locate(format = format, text = text, path = key.path)?.key,
                label = "not a setting of this config",
                help = listOfNotNull(closestMatch(word = key.path.last().toString(), candidates = key.known)?.let { "did you mean $it?" }),
            )
        }
        logger.warn(report(head = "${file.name}: $head", diagnostics = diagnostics, note = note))
    }

    /** [text] is the file as read, or null when reading it failed. */
    fun loadFailed(error: Exception, text: String?, isReload: Boolean) {
        val action = if (isReload) "reloaded" else "loaded"
        val note = if (isReload) "kept the values from before the reload; the file was not changed" else "the file was not changed"
        val diagnostics = diagnosticsOf(error = error, text = text, location = file.path, access = "read")
        logger.error(report(head = "${file.name} was not $action: ${summaryOf(error)}", diagnostics = diagnostics, note = note))
        logger.debug("${file.name} was not $action", error)
    }

    fun saveFailed(error: Exception) {
        val note = when {
            !file.exists() -> null
            error is IOException -> "${file.name} on disk is unchanged: PaperInk writes a temporary file and only then replaces it"
            else -> "the file was not changed"
        }
        val diagnostics = diagnosticsOf(error = error, text = null, location = null, access = "write")
        logger.error(report(head = "${file.name} was not saved: ${summaryOf(error)}", diagnostics = diagnostics, note = note))
        logger.debug("${file.name} was not saved", error)
    }

    private fun report(head: String, diagnostics: List<Diagnostic>, note: String?): String =
        buildString {
            append(head)
            diagnostics.forEachIndexed { index, diagnostic ->
                val notes = if (index == diagnostics.lastIndex) listOfNotNull(note) else emptyList()
                append('\n').append(diagnostic.render(paint = paint, extraNotes = notes))
            }
        }

    private fun summaryOf(error: Exception): String =
        when (error) {
            is SerializationException -> when {
                error.line > 0 -> "invalid ${formatName()} on line ${error.line}"
                error.path.isNotEmpty() -> "wrong value at ${pathText(error.path)}"
                else -> error.title
            }
            is ConfigValidationException -> if (error.violations.size == 1) "1 value breaks the rules" else "${error.violations.size} values break the rules"
            else -> ioReason(error)
        }

    // access: "read" or "write", what PaperInk could not do to the file.
    private fun diagnosticsOf(error: Exception, text: String?, location: String?, access: String): List<Diagnostic> =
        when (error) {
            is SerializationException -> listOf(
                Diagnostic(
                    severity = Severity.ERROR,
                    title = error.title,
                    location = location,
                    text = text,
                    span = text?.let { spanOf(error, it) },
                    label = error.label,
                    help = listOfNotNull(error.help),
                ),
            )
            is ConfigValidationException -> error.violations.map {
                Diagnostic(
                    severity = Severity.ERROR,
                    title = it.toString(),
                    location = location,
                    text = text,
                    span = text?.let { fileText -> locate(format = format, text = fileText, path = listOf(it.key))?.valueOrKey() },
                )
            }
            else -> listOf(
                Diagnostic(
                    severity = Severity.ERROR,
                    title = "cannot $access ${(error as? FileSystemException)?.file ?: file.path}",
                    help = listOfNotNull(
                        "give the server's user $access access to ${file.absoluteFile.parent}".takeIf { error is AccessDeniedException },
                    ),
                ),
            )
        }

    private fun spanOf(error: SerializationException, text: String): Span? =
        when {
            error.line > 0 -> Span(line = error.line, column = error.column, length = 1)
            error.path.isNotEmpty() -> locate(format = format, text = text, path = error.path)?.valueOrKey()
            else -> null
        }

    private fun formatName(): String =
        when (format) {
            Yaml -> "YAML"
            Json -> "JSON"
            Toml -> "TOML"
            else -> "syntax"
        }
}

private fun ioReason(error: Exception): String =
    when (error) {
        is AccessDeniedException -> "permission denied"
        is NoSuchFileException -> "the file does not exist"
        else -> error.message ?: error.javaClass.simpleName
    }

/** A path as a person writes it: `kits.starter.items[2].amount`. */
internal fun pathText(path: List<Any>): String =
    buildString {
        for (key in path) {
            if (key is Int) {
                append('[').append(key).append(']')
            } else {
                if (isNotEmpty()) append('.')
                append(key)
            }
        }
    }
