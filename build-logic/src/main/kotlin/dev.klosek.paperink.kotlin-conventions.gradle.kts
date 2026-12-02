plugins {
    kotlin("jvm")
}

// JitPack serves modules as com.github.<user>.<repo>:<module>:<tag>. Building with the same coordinates
// keeps the paperink-core dependency in bukkit's POM resolvable from JitPack.
val onJitPack = System.getenv("JITPACK") == "true"
group = if (onJitPack) "${System.getenv("GROUP")}.${System.getenv("ARTIFACT")}" else "dev.klosek.paperink"
version = if (onJitPack) System.getenv("VERSION") else "0.1.0-SNAPSHOT"

kotlin {
    jvmToolchain(25)
}
