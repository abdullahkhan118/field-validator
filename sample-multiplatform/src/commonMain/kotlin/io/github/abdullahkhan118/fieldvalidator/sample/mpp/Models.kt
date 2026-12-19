package io.github.abdullahkhan118.fieldvalidator.sample.mpp

import io.github.abdullahkhan118.fieldvalidator.annotations.Check
import io.github.abdullahkhan118.fieldvalidator.annotations.Email
import io.github.abdullahkhan118.fieldvalidator.annotations.NotBlank
import io.github.abdullahkhan118.fieldvalidator.annotations.Pattern
import io.github.abdullahkhan118.fieldvalidator.annotations.Range
import kotlin.jvm.JvmInline

/** Common code: the same checks on every target. */
data class Member(
    @NotBlank val name: String,
    @Range(min = 18) val age: Int,
    val emails: List<@Email String> = emptyList(),
)

class Booking(val start: Int, var end: Int) {
    @Check(message = "end must not be before start")
    private fun inOrder() = end >= start
}

@JvmInline
value class Code(@Pattern("[A-Z]{3}") val value: String)

fun greet(@NotBlank name: String): String = "Hello, $name"
