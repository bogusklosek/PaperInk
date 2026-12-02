package dev.klosek.paperink.core.serialization

import java.math.BigInteger

private const val WHOLE_NUMBER = "a whole number"

/** The words a server admin reads for a type name of PaperInk's messages: "a whole number" for Int. */
internal fun plainType(typeName: String): String =
    when (typeName) {
        "Int", "Long", "Short", "Byte" -> WHOLE_NUMBER
        "Double", "Float" -> "a number"
        "Boolean" -> "true or false"
        "String" -> "text"
        "Char" -> "one character"
        "UUID" -> "a UUID"
        "Duration" -> "a duration"
        "list" -> "a list"
        "map" -> "a section"
        else -> typeName
    }

/** A [raw] value that is not [plainExpected], told in plain words; [reason] is the message for developers. */
internal fun wrongValue(reason: String, plainExpected: String, raw: Any, cause: Throwable? = null): SerializationException {
    // A whole number that a whole-number field rejects is too big for it, like 3000000000 for an Int.
    val outOfRange = plainExpected == WHOLE_NUMBER && (raw is Int || raw is Long || raw is BigInteger)
    return SerializationException(
        reason = reason,
        cause = cause,
        title = if (outOfRange) "$raw is out of range" else "expected $plainExpected, found ${shown(raw)}",
        label = if (outOfRange) "out of range" else "not $plainExpected",
        help = if (outOfRange) null else helpFor(plainExpected),
    )
}

private fun helpFor(plainExpected: String): String? =
    when (plainExpected) {
        WHOLE_NUMBER -> "use digits only"
        "a number" -> "use digits, with a dot for decimals"
        "a duration" -> "write a number and a unit, such as 30s, 5m or 1h 30m"
        else -> null
    }

// Text as it is, unless only quotes would show that it is empty or has spaces at an end.
private fun shown(raw: Any): String =
    when (raw) {
        is Map<*, *> -> "a section"
        is Collection<*> -> "a list"
        is String -> if (raw.isBlank() || raw != raw.trim()) "\"$raw\"" else raw
        else -> raw.toString()
    }

/** The candidate that [word] most likely meant, ignoring case, or null when none is close enough to be a typo. */
internal fun closestMatch(word: String, candidates: Collection<String>): String? =
    candidates
        .map { it to editDistance(a = word.lowercase(), b = it.lowercase()) }
        .filter { (candidate, distance) -> distance <= maxOf(a = 1, b = candidate.length / 3) }
        .minByOrNull { it.second }
        ?.first

// The fewest one-character edits that turn a into b, counting a swap of two neighbours, the usual typo, as one.
private fun editDistance(a: String, b: String): Int {
    val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            val substitution = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(a = d[i - 1][j] + 1, b = d[i][j - 1] + 1, c = d[i - 1][j - 1] + substitution)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(a = d[i][j], b = d[i - 2][j - 2] + 1)
        }
    }
    return d[a.length][b.length]
}
