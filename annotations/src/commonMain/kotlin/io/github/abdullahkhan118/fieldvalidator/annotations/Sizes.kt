package io.github.abdullahkhan118.fieldvalidator.annotations

/**
 * The annotated text, collection, map or array must not be empty. Only allowed on non-null types.
 * Works on `String`, `CharSequence`, `Collection` (`List`, `Set`, ...), `Map` and arrays.
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class NotEmpty(val message: String = "")

/**
 * The length of the annotated text, or the size of the collection, map or array, must be in
 * `[min, max]`. An omitted bound is unbounded.
 *
 * `min > max` or a negative `min` is a compile error. Use [FixedSize] for an exact size.
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class Size(val min: Int = 0, val max: Int = Int.MAX_VALUE, val message: String = "")

/** The annotated text, collection, map or array must have exactly [value] elements (or characters). */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class FixedSize(val value: Int, val message: String = "")
