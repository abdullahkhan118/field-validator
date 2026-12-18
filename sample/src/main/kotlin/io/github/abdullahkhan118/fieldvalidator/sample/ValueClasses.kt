package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.annotations.DecimalRange
import io.github.abdullahkhan118.fieldvalidator.annotations.Email
import io.github.abdullahkhan118.fieldvalidator.annotations.NotEmpty
import io.github.abdullahkhan118.fieldvalidator.annotations.Pattern
import io.github.abdullahkhan118.fieldvalidator.annotations.Positive
import io.github.abdullahkhan118.fieldvalidator.annotations.Range
import io.github.abdullahkhan118.fieldvalidator.annotations.Size
import kotlinx.serialization.Serializable

/*
 * Reusable validation with value classes
 * --------------------------------------
 * Declare a rule once, in a value class, and use the type wherever the rule applies. Every instance is checked
 * when it is created (constructor, JSON decoding, ...), so a `Customer` can never hold an invalid `EmailAddress`,
 * and a function that takes an `EmailAddress` never has to re-check it. `@JvmInline` value classes are stored as
 * the underlying value at runtime, so the type costs nothing extra.
 */

/** An e-mail address, checked once here instead of at every `String` that should be one. */
@Serializable
@JvmInline
value class EmailAddress(@Email val value: String)

/** Several constraints on one value: checked in declaration order, the first violation wins. */
@Serializable
@JvmInline
value class Username(@Size(min = 3, max = 16) @Pattern("[a-z0-9_]+") val value: String)

@Serializable
@JvmInline
value class Age(@Range(min = 0, max = 150) val years: Int)

@Serializable
@JvmInline
value class Percent(@DecimalRange(min = 0.0, max = 100.0) val value: Double)

@Serializable
@JvmInline
value class Quantity(@Positive val value: Int)

/** Strictly greater than zero: a price of 0.0 is rejected. */
@Serializable
@JvmInline
value class Price(@DecimalRange(min = 0.0, minInclusive = false) val amount: Double)

/** ISO 3166-1 alpha-2 country code, e.g. `GB`. */
@Serializable
@JvmInline
value class CountryCode(@Pattern("[A-Z]{2}") val code: String)

/** No annotations needed here: every field is a validated type. */
@Serializable
data class Customer(
    val username: Username,
    val email: EmailAddress,
    val age: Age,
    val country: CountryCode,
    /** Optional: `null` is fine, a present address is an `EmailAddress` and therefore valid. */
    val backupEmail: EmailAddress? = null,
)

@Serializable
data class OrderLine(val sku: String, val quantity: Quantity, val unitPrice: Price) {
    val total: Double get() = quantity.value * unitPrice.amount
}

/** Value classes compose with ordinary constraints: the list itself must not be empty. */
@Serializable
data class Order(
    val customer: Customer,
    @NotEmpty val lines: List<OrderLine>,
    val discount: Percent = Percent(0.0),
) {
    val total: Double get() = lines.sumOf { it.total } * (1 - discount.value / 100)
}

/** The same `EmailAddress` type reused in an unrelated place: the rule comes with it. */
class Newsletter {
    private val subscribers = mutableSetOf<EmailAddress>()

    /** Returns `false` if the address was already subscribed (value classes compare by value). */
    fun subscribe(email: EmailAddress): Boolean = subscribers.add(email)

    val size: Int get() = subscribers.size
}

/** A function taking validated types: it cannot be called with an unchecked `String` or `Int`. */
fun sendWelcome(to: EmailAddress, name: Username): String = "Welcome ${name.value}! A mail is on its way to ${to.value}."
