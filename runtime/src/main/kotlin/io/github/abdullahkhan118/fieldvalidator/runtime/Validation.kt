package io.github.abdullahkhan118.fieldvalidator.runtime

import kotlinx.serialization.Serializable

/**
 * One violated constraint.
 *
 * @property field the property name, e.g. `age`
 * @property message the violated constraint, e.g. `must be in 18..150`, or a custom message
 * @property className the declaring class, e.g. `User` or `Outer.Inner`; empty if unknown
 */
@Serializable
data class ValidationError(
    val field: String,
    val message: String,
    val className: String = "",
) {
    /** `User.age: must be in 18..150`. Never contains the offending value. */
    override fun toString(): String = (if (className.isEmpty()) field else "$className.$field") + ": " + message
}

/** The outcome of a validation: a list of violations (empty when valid). */
@Serializable
data class ValidationResult(
    val errors: List<ValidationError> = emptyList(),
) {
    val isValid: Boolean get() = errors.isEmpty()

    operator fun plus(other: ValidationResult): ValidationResult =
        ValidationResult(errors + other.errors)

    companion object {
        val valid = ValidationResult()
    }
}

/**
 * Thrown while constructing an object that violates a constraint. v0.1.0 is fail-fast, so
 * [result] holds exactly the first violation, but the type already allows several.
 */
class ValidationException(val result: ValidationResult) :
    IllegalArgumentException(result.errors.joinToString("; "))

/** Throws [ValidationException] if this result contains errors. */
fun ValidationResult.throwIfInvalid() {
    if (!isValid) throw ValidationException(this)
}
