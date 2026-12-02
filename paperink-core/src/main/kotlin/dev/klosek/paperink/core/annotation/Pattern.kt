package dev.klosek.paperink.core.annotation

/** The text must match [regex] as a whole; a value that does not fails the load and the save. Fits String. */
@Target(AnnotationTarget.PROPERTY)
annotation class Pattern(val regex: String)
