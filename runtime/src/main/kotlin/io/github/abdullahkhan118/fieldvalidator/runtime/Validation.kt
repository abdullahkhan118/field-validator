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
 * Thrown while constructing an object (or calling a function, or assigning a property) that violates a constraint.
 * By default checks are fail-fast and [result] holds the first violation; with `collectAllViolations` it holds
 * every violation of the object (or call) at once.
 */
class ValidationException(val result: ValidationResult) :
    IllegalArgumentException(result.errors.joinToString("; "))

/** Throws [ValidationException] if this result contains errors. */
fun ValidationResult.throwIfInvalid() {
    if (!isValid) throw ValidationException(this)
}

/**
 * Gathers the violations of one object (or call) in `collectAllViolations` mode and throws them together.
 * Created by the generated code; there is no reason to use it directly.
 */
class ViolationCollector {
    private val errors = ArrayList<ValidationError>()

    /** Records the violations [exception] carries. */
    fun add(exception: ValidationException) {
        errors += exception.result.errors
    }

    /** Throws one [ValidationException] with every recorded violation, if there are any. */
    fun throwIfAny() {
        if (errors.isNotEmpty()) throw ValidationException(ValidationResult(errors.toList()))
    }
}
