package io.github.abdullahkhan118.fieldvalidator.annotations

/**
 * The annotated `String` must be one of [values] (case sensitive). For numbers use [OneOfIntegers] or
 * [OneOfDecimals]. An empty [values] is a compile error.
 *
 * (Called `Distinct` in earlier previews; renamed because "distinct" suggests uniqueness.)
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class OneOf(val values: Array<String>, val message: String = "")

/**
 * The annotated `String` must fully match [regex] (`Regex.matches`, not a partial find).
 * A regex that does not compile is a compile error. The regex is compiled once and cached.
 *
 * @property ignoreCase match case-insensitively
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Pattern(val regex: String, val ignoreCase: Boolean = false, val message: String = "")

/**
 * The annotated text must contain at least one non-whitespace character. Only allowed on non-null
 * types: a nullable type contradicts the rule, so declare it as `String`, not `String?`.
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class NotBlank(val message: String = "")

/**
 * The annotated text must look like an e-mail address: `local@domain.tld` with at least one dot in the
 * domain (stricter than Jakarta's `@Email`, which also accepts `a@b`).
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.SOURCE)
annotation class Email(val message: String = "")
