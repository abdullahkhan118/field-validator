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

/**
 * Walks the elements a per-element constraint checks (`List<@Email String>`, `Map<String, @Positive Int>`), for the
 * generated code. [kind]: [ELEMENTS] of an `Iterable` or array, the [KEYS] or the [VALUES] of a `Map`. A `null`
 * container has no elements. Failures are named by position (`tags[2]`, `scores.values[0]`), never by value.
 */
class ConstraintElements(container: Any?, private val property: String, private val kind: Int) {
    private val iterator: Iterator<Any?> = when (container) {
        null -> emptyList<Any?>().iterator()
        is Map<*, *> -> if (kind == KEYS) container.keys.iterator() else container.values.iterator()
        is Iterable<*> -> container.iterator()
        is Array<*> -> container.iterator()
        else -> throw IllegalArgumentException("field-validator: cannot iterate ${container::class}")
    }
    private var index = -1
    private var current: Any? = null

    /** Moves to the next element; `false` when there is none. */
    fun advance(): Boolean {
        if (!iterator.hasNext()) return false
        current = iterator.next()
        index++
        return true
    }

    /** The current element. */
    fun current(): Any? = current

    /** The name used in messages for the current element. */
    fun name(): String = when (kind) {
        KEYS -> "$property.keys[$index]"
        VALUES -> "$property.values[$index]"
        else -> "$property[$index]"
    }

    companion object {
        const val ELEMENTS = 0
        const val KEYS = 1
        const val VALUES = 2
    }
}
