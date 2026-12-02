package dev.klosek.paperink.core.config

@JvmInline
value class ConfigVersion(val number: Int) {
    init {
        require(number >= 1) { "a config version starts at 1, was $number" }
    }
}
