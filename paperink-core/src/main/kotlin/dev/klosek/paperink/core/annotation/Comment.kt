package dev.klosek.paperink.core.annotation

/** Written above the property as `# ` lines (YAML and TOML); a \n starts another line. */
@Target(AnnotationTarget.PROPERTY)
annotation class Comment(val value: String)
