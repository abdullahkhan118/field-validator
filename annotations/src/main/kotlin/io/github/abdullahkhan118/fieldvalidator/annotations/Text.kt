package io.github.abdullahkhan118.fieldvalidator.annotations

/**
 * The annotated value must be one of the listed values. Give exactly one of the three parameters, matching
 * the property type:
 *
 * ```kotlin
 * @OneOf(strings = ["ADMIN", "USER"]) val role: String
 * @OneOf(integers = [1, 2, 3, 5, 8]) val level: Int          // Byte, Short, Int or Long
 * @OneOf(decimals = [0.25, 0.5, 1.0]) val ratio: Double     // Float or Double
 * ```
 *
 * Strings are compared case-sensitively. Giving none, several, or an empty list is a compile error, and so
 * is using the wrong parameter for the property type.
 *
 * (Called `Distinct` in earlier previews; renamed because "distinct" suggests uniqueness.)
 *
 * @property strings the allowed `String` values
 * @property integers the allowed whole-number values
 * @property decimals the allowed `Float` / `Double` values
 * @property message replaces the default text (`must be one of [...]`)
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class OneOf(
    val strings: Array<String> = [],
    val integers: LongArray = [],
    val decimals: DoubleArray = [],
    val message: String = "",
)

/**
 * The annotated `String` must fully match [regex] (`Regex.matches`, not a partial find).
 * A regex that does not compile is a compile error. The regex is compiled once and cached.
 *
 * @property ignoreCase match case-insensitively
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class Pattern(val regex: String, val ignoreCase: Boolean = false, val message: String = "")

/**
 * The annotated text must contain at least one non-whitespace character. Only allowed on non-null
 * types: a nullable type contradicts the rule, so declare it as `String`, not `String?`.
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class NotBlank(val message: String = "")

/**
 * The annotated text must look like an e-mail address: `local@domain.tld` with at least one dot in the
 * domain (stricter than Jakarta's `@Email`, which also accepts `a@b`).
 */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class Email(val message: String = "")
