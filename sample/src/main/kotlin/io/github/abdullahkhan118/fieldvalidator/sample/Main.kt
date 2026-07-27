package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

fun main() {
    try {
        User(name = "Abdu", email = "abdullah.khan@gmail.com", age = -1, role = "OWNER")
    } catch (e: ValidationException) {
        // Fail-fast: only the first violated constraint ("name" fails @Pattern before
        // @Range or @Distinct are ever checked) is reported. No explicit validate() call
        // needed here — the compiler plugin injects it into User's own constructor.
        println("  ${e.result.errors.single().let { "${it.field}: ${it.message}" }}")
    }
}
