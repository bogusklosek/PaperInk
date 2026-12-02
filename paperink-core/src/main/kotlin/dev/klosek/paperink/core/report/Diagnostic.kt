package dev.klosek.paperink.core.report

import dev.klosek.paperink.core.format.Span

/** [style] is the ANSI code of the word and the carets: bold red or bold yellow. */
internal enum class Severity(val word: String, val style: String) {
    ERROR(word = "error", style = "1;31"),
    WARNING(word = "warning", style = "1;33"),
}

/**
 * One problem, drawn like a compiler error: what is wrong, the file, the line with a caret under the [span], and
 * what to do about it. Without a [span] it has no code frame, without a [location] no file line either.
 */
internal class Diagnostic(
    val severity: Severity,
    val title: String,
    val location: String? = null,
    val text: String? = null,
    val span: Span? = null,
    val label: String? = null,
    val help: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
)

internal fun Diagnostic.render(paint: Paint, extraNotes: List<String> = emptyList()): String {
    val lines = text?.lines().orEmpty()
    val shown = span?.takeIf { it.line in 1..lines.size }
    // The line before and after give the place away, a section header or the key above; blank ones say nothing.
    val numbers = shown?.let { (it.line - 1..it.line + 1).filter { n -> n == it.line || n in 1..lines.size && lines[n - 1].isNotBlank() } }.orEmpty()
    val width = (numbers.maxOrNull() ?: 1).toString().length
    val pad = " ".repeat(width)
    return buildString {
        append(paint.of(severity, severity.word)).append(paint.bold(": $title"))
        if (location != null) {
            val place = if (shown != null) "$location:${shown.line}:${shown.column}" else location
            append('\n').append(pad).append(paint.boldBlue("--> ")).append(paint.cyan(place))
        }
        if (shown != null) {
            append('\n').append(paint.boldBlue("$pad |"))
            for (number in numbers) {
                val line = lines[number - 1]
                append('\n').append(paint.boldBlue("${number.toString().padStart(width)} |")).append(' ').append(displayed(line))
                if (number == shown.line) append('\n').append(paint.boldBlue("$pad |")).append(' ').append(marker(line = line, span = shown, paint = paint))
            }
            append('\n').append(paint.boldBlue("$pad |"))
        }
        for (advice in help) append('\n').append(pad).append(' ').append(paint.boldBlue("= ")).append(paint.boldGreen("help")).append(": ").append(advice)
        for (note in notes + extraNotes) append('\n').append(pad).append(' ').append(paint.boldBlue("= ")).append(paint.bold("note")).append(": ").append(note)
    }
}

// Carets under the span, cut at the end of the line, and at least one, so an empty value still gets pointed at.
private fun Diagnostic.marker(line: String, span: Span, paint: Paint): String {
    val start = minOf(a = span.column - 1, b = line.length)
    val end = start + minOf(a = span.length, b = line.length - start)
    val carets = "^".repeat(maxOf(a = 1, b = displayed(line.substring(startIndex = start, endIndex = end)).length))
    val indent = " ".repeat(displayed(line.substring(startIndex = 0, endIndex = start)).length)
    return indent + paint.of(severity, if (label == null) carets else "$carets $label")
}

// A tab shows as an arrow, so a tab in the indentation can be seen; it keeps the 4 columns of a usual tab stop.
private fun displayed(line: String): String = line.replace("\t", "→   ")
