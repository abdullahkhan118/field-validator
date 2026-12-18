package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.annotations.Email
import io.github.abdullahkhan118.fieldvalidator.annotations.OneOf
import io.github.abdullahkhan118.fieldvalidator.annotations.Pattern
import io.github.abdullahkhan118.fieldvalidator.annotations.Range
import kotlinx.serialization.Serializable

@Serializable
data class User(
    @field:Pattern(regex = "[A-Za-z ]{2,32}")
    val name: String,

    @field:Email
    val email: String,

    @field:Range(min = 18, max = 150)
    val age: Int,

    @field:OneOf(strings = ["ADMIN", "USER", "GUEST"])
    val role: String,
)
