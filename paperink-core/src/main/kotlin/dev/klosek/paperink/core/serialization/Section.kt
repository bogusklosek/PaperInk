package dev.klosek.paperink.core.serialization

/** A map written with comments: [header] on top and, above each entry, the text in [comments] under its key. */
class Section(val header: String?, val comments: Map<String, String>) : LinkedHashMap<String, Any?>()
