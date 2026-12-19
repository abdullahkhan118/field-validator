package io.github.abdullahkhan118.fieldvalidator.annotations

import kotlin.reflect.KClass

/**
 * Turns your own annotation into a constraint, checked by [validatedBy] wherever the annotation is used, exactly like
 * the built-in ones (constructors, `copy()`, setters, function parameters, elements):
 *
 * ```kotlin
 * @Constraint(validatedBy = EvenValidator::class)
 * @Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
 * annotation class Even(val message: String = "")
 *
 * object EvenValidator : ConstraintValidator<Int> {
 *     override val defaultMessage = "must be even"
 *     override fun isValid(value: Int) = value % 2 == 0
 * }
 *
 * class Pair(@Even val size: Int)   // Pair.size: must be even
 * ```
 *
 * The validator must be an `object`, and the annotated type must be its type argument or a subtype; otherwise it is a
 * compile error. A `message` parameter on your annotation, if it has one, replaces the default message. `null` passes.
 */
@Target(AnnotationTarget.ANNOTATION_CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class Constraint(val validatedBy: KClass<out ConstraintValidator<*>>)

/** Implements a custom [Constraint]. */
interface ConstraintValidator<in T : Any> {
    /** Used when the annotation has no `message` or it is empty. Never include the value. */
    val defaultMessage: String

    /** `true` when [value] is valid. */
    fun isValid(value: T): Boolean
}
