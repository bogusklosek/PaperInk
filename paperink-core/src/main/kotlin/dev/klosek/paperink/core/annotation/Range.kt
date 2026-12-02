package dev.klosek.paperink.core.annotation

/**
 * The number must be from [min] to [max], both included; leave one out for no limit on that side. A value outside
 * fails the load and the save. Fits whole numbers and decimals.
 */
@Target(AnnotationTarget.PROPERTY)
annotation class Range(val min: Long = Long.MIN_VALUE, val max: Long = Long.MAX_VALUE)
