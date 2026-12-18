package io.github.abdullahkhan118.fieldvalidator.annotations.numeric.int

/**
 * The annotated `Int` must be in `[min, max]` (both inclusive). An omitted bound is unbounded.
 *
 * Place it on a primary-constructor parameter (`val`, `var` or plain), or with `@property:` /
 * `@field:` on one. The compiler plugin inserts the check into the class's constructor, so it also
 * applies to `copy()`, secondary constructors and decoding. `null` values pass.
 * Using it on a type other than `Int`, or anywhere but a primary-constructor parameter,
 * is a compile error.
 * `min > max` is a compile error.
 *
 * @property min smallest allowed value
 * @property max largest allowed value
 * @property message replaces the default text (`must be in min..max`) when not empty
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Range(val min: Int = Int.MIN_VALUE, val max: Int = Int.MAX_VALUE, val message: String = "")

/**
 * The annotated `Int` must be one of [values]. For `String` use
 * [io.github.abdullahkhan118.fieldvalidator.annotations.string.Distinct].
 *
 * Place it on a primary-constructor parameter (`val`, `var` or plain), or with `@property:` /
 * `@field:` on one. The compiler plugin inserts the check into the class's constructor, so it also
 * applies to `copy()`, secondary constructors and decoding. `null` values pass.
 * Using it on a type other than `Int`, or anywhere but a primary-constructor parameter,
 * is a compile error.
 * An empty [values] is a compile error.
 *
 * @property values the allowed values
 * @property message replaces the default text (`must be one of [...]`) when not empty
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Distinct(val values: IntArray, val message: String = "")
