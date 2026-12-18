package io.github.abdullahkhan118.fieldvalidator.annotations.numeric.double

/**
 * Numeric range (inclusive on both ends): the annotated value must be in `[min, max]`.
 *
 * Defaults to the full finite range; `NaN` never satisfies a range.
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Range(val min: Double = -Double.MAX_VALUE, val max: Double = Double.MAX_VALUE, val message: String = "")

/**
 * The annotated numeric value must be one of [values]. For `String` properties, use
 * [io.github.abdullahkhan118.fieldvalidator.annotations.string.Distinct].
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Distinct(val values: DoubleArray, val message: String = "")
