package io.github.abdullahkhan118.fieldvalidator.annotations

/*
 * Where to put a constraint
 * -------------------------
 * On a primary-constructor parameter (`val`, `var` or plain), also written `@property:` / `@field:`,
 * or on a parameter of a function. The compiler plugin inserts the check, so it covers `copy()`,
 * secondary constructors, JSON decoding and every call of the function.
 *
 * Common rules for every constraint annotation:
 *  - a `null` value passes (except NotEmpty / NotBlank, which are only allowed on non-null types);
 *  - using one on an unsupported type is a compile error;
 *  - the failure message names the class, property and constraint, never the value;
 *  - `message` replaces the default text when it is not empty.
 */

/**
 * The annotated integer (`Byte`, `Short`, `Int` or `Long`) must be in `[min, max]`, both inclusive.
 * An omitted bound is unbounded, so `@Range(min = 1)` means "at least 1". For `Float` / `Double` use
 * [DecimalRange].
 *
 * `min > max` is a compile error.
 *
 * @property min smallest allowed value
 * @property max largest allowed value
 * @property message replaces the default text (`must be in min..max`)
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Range(val min: Long = Long.MIN_VALUE, val max: Long = Long.MAX_VALUE, val message: String = "")

/**
 * The annotated `Float` or `Double` must be between [min] and [max]. Bounds are inclusive unless
 * [minInclusive] / [maxInclusive] is `false`. An omitted bound is unbounded. `NaN` never passes.
 *
 * `min > max` is a compile error.
 *
 * @property message replaces the default text (`must be in [min, max]`)
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class DecimalRange(
    val min: Double = -Double.MAX_VALUE,
    val max: Double = Double.MAX_VALUE,
    val minInclusive: Boolean = true,
    val maxInclusive: Boolean = true,
    val message: String = "",
)

/** The annotated number (any of the six numeric types) must be greater than zero. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Positive(val message: String = "")

/** The annotated number must be zero or greater. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class PositiveOrZero(val message: String = "")

/** The annotated number must be less than zero. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Negative(val message: String = "")

/** The annotated number must be zero or less. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class NegativeOrZero(val message: String = "")

/** The annotated number must not be zero. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class NonZero(val message: String = "")

/**
 * The annotated integer (`Byte`, `Short`, `Int` or `Long`) must be one of [values].
 * An empty [values] is a compile error.
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class OneOfIntegers(val values: LongArray, val message: String = "")

/**
 * The annotated `Float` or `Double` must be one of [values].
 * An empty [values] is a compile error.
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class OneOfDecimals(val values: DoubleArray, val message: String = "")
