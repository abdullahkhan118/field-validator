package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.annotations.Constraint
import io.github.abdullahkhan118.fieldvalidator.annotations.ConstraintValidator

/** A custom constraint: an annotation marked with `@Constraint`, and the object that decides. */
@Constraint(validatedBy = IbanValidator::class)
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
annotation class Iban(val message: String = "")

/** ISO 13616 check: country code, check digits, mod-97 remainder of 1. */
object IbanValidator : ConstraintValidator<CharSequence> {
    override val defaultMessage = "must be a valid IBAN"

    override fun isValid(value: CharSequence): Boolean {
        val iban = value.filterNot { it == ' ' }.toString().uppercase()
        if (!Regex("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}").matches(iban)) return false
        val digits = (iban.drop(4) + iban.take(4)).map { if (it.isLetter()) (it - 'A' + 10).toString() else it.toString() }.joinToString("")
        return digits.toBigInteger().mod(97.toBigInteger()) == 1.toBigInteger()
    }
}

/** Used like any built-in constraint. */
data class Payee(val name: String, @Iban val account: String)
