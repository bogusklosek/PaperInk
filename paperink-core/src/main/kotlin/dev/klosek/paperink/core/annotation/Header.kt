package dev.klosek.paperink.core.annotation

/** Written at the start of the class's block as `# ` lines (YAML and TOML); a file's top gets a blank line after it. */
@Target(AnnotationTarget.CLASS)
annotation class Header(val value: String)
