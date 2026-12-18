package io.github.abdullahkhan118.fieldvalidator.annotations.string

/**
 * The annotated `String` must be one of [values] (case sensitive). For numbers use the `Distinct`
 * in the matching `annotations.numeric.*` package.
 *
 * Place it on a primary-constructor parameter (`val`, `var` or plain), or with `@property:` /
 * `@field:` on one. The compiler plugin inserts the check into the class's constructor, so it also
 * applies to `copy()`, secondary constructors and decoding. `null` values pass.
 * Using it on a type other than `String`, or anywhere but a primary-constructor parameter,
 * is a compile error.
 * An empty [values] is a compile error.
 *
 * @property values the allowed values
 * @property message replaces the default text (`must be one of [...]`) when not empty
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Distinct(val values: Array<String>, val message: String = "")

/**
 * The annotated `String` must fully match [regex] (`Regex.matches`, not a partial find).
 *
 * Place it on a primary-constructor parameter (`val`, `var` or plain), or with `@property:` /
 * `@field:` on one. The compiler plugin inserts the check into the class's constructor, so it also
 * applies to `copy()`, secondary constructors and decoding. `null` values pass.
 * Using it on a type other than `String`, or anywhere but a primary-constructor parameter,
 * is a compile error.
 * A regex that does not compile is a compile error. The regex is compiled once and cached.
 * The failure message never contains the checked value.
 *
 * @property regex the pattern the whole value must match
 * @property message replaces the default text (`does not match pattern '...'`) when not empty
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Pattern(val regex: String, val message: String = "")
