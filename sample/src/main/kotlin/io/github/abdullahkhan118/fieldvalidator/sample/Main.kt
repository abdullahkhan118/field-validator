package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import kotlinx.serialization.json.Json

/** Shows a valid object, an invalid one, `copy()` and JSON decoding. Run with `./gradlew :sample:run`. */
fun main() {
    val ada = User(name = "Ada Lovelace", email = "ada@example.com", age = 36, role = "ADMIN")
    println("valid:    $ada")

    attempt("invalid:  ") { User(name = "1", email = "ada@example.com", age = 36, role = "ADMIN") }
    attempt("copy():   ") { ada.copy(age = 500) }

    val json = Json { ignoreUnknownKeys = true }
    println("decoded:  " + json.decodeFromString<User>("""{"name":"Alan Turing","email":"alan@example.com","age":41,"role":"USER"}"""))
    attempt("decoding: ") { json.decodeFromString<User>("""{"name":"Alan Turing","email":"alan@example.com","age":3,"role":"USER"}""") }
}

private fun attempt(label: String, block: () -> Any) {
    try {
        println(label + block())
    } catch (e: ValidationException) {
        // The message names class, property and constraint, never the offending value.
        println(label + "rejected -> " + e.message)
    }
}
