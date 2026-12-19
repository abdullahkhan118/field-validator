package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.annotations.AssertTrue
import io.github.abdullahkhan118.fieldvalidator.annotations.DecimalRange
import io.github.abdullahkhan118.fieldvalidator.annotations.Email
import io.github.abdullahkhan118.fieldvalidator.annotations.FixedSize
import io.github.abdullahkhan118.fieldvalidator.annotations.NotBlank
import io.github.abdullahkhan118.fieldvalidator.annotations.NotEmpty
import io.github.abdullahkhan118.fieldvalidator.annotations.OneOf
import io.github.abdullahkhan118.fieldvalidator.annotations.Past
import io.github.abdullahkhan118.fieldvalidator.annotations.Pattern
import io.github.abdullahkhan118.fieldvalidator.annotations.Positive
import io.github.abdullahkhan118.fieldvalidator.annotations.PositiveOrZero
import io.github.abdullahkhan118.fieldvalidator.annotations.Range
import io.github.abdullahkhan118.fieldvalidator.annotations.Size
import java.time.LocalDate

/** Every kind of constraint on one class. Constructing an instance with a bad value throws. */
class Product(
    /** Letters and dashes only, case-insensitive. */
    @Pattern("[a-z-]+", ignoreCase = true) val slug: String,
    /** At least one visible character. */
    @NotBlank val title: String,
    /** Between 1 and 5 tags, none of them required to be unique here (use a `Set` for that). */
    @Size(min = 1, max = 5) val tags: List<String>,
    /** Exactly 3 characters, e.g. a currency code. */
    @FixedSize(3) val currency: String,
    /** Money amount: greater than zero, at most 1,000,000 (exclusive upper bound not needed here). */
    @DecimalRange(min = 0.0, max = 1_000_000.0, minInclusive = false) val price: Double,
    /** Stock level: whole numbers from zero up. */
    @Range(min = 0) val stock: Int,
    /** Only these star ratings exist. */
    @OneOf(integers = [1, 2, 3, 4, 5]) val rating: Int,
    @Positive val weightGrams: Long,
    @OneOf(strings = ["DRAFT", "PUBLISHED", "ARCHIVED"]) val status: String,
    @Email val supportEmail: String,
    @Past val createdOn: LocalDate,
    @AssertTrue val termsAccepted: Boolean,
    /** Optional: `null` passes, a non-null value must still be a non-empty list. */
    val relatedIds: List<Long>? = null,
)

/** A class holding a list of self-validating objects, plus rules on the list itself. */
class Team(
    @NotBlank val name: String,
    @NotEmpty @Size(max = 10) val members: List<User>,
)

/** Constraints on function parameters are checked on entry: an invalid call never runs any of the body. */
fun transfer(
    @NotBlank from: String,
    @NotBlank to: String,
    @DecimalRange(min = 0.0, minInclusive = false) amount: Double,
): String = "moved $amount from $from to $to"

/** A constrained `var` is checked on every assignment, including `balanceCents -= cents` below. */
class Account(@Range(min = 0) var balanceCents: Long) {
    fun withdraw(@Positive cents: Long): Long {
        balanceCents -= cents
        return balanceCents
    }
}

/** Works on local functions too. */
fun total(prices: List<Double>): Double {
    fun add(@PositiveOrZero sum: Double, @PositiveOrZero price: Double) = sum + price
    return prices.fold(0.0) { sum, price -> add(sum, price) }
}

/**
 * Properties declared in the class body are validated too: their initial value after construction, every
 * later assignment through the setter, and values assigned by secondary constructors.
 */
class Settings(
    @NotBlank val label: String
) {
    @Range(min = 1, max = 10) var retries: Int = 3

    constructor(label: String, retries: Int) : this(label) {
        this.retries = retries
    }
}

/** Constraints on elements, keys and values: each one is checked and named by position (`recipients[1]`). */
data class Mailing(
    @NotEmpty val recipients: List<@Email String>,
    val priorities: Map<@NotBlank String, @Range(min = 1, max = 5) Int> = emptyMap(),
)
