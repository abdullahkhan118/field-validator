package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** Decoding goes through serialization's synthetic constructor, which must be checked too. */
class JsonDecodingTest {

    @Test
    fun `valid JSON decodes`() {
        val user = Json.decodeFromString<User>("""{"name":"Ada Lovelace","email":"ada@example.com","age":36,"role":"ADMIN"}""")
        assertEquals(36, user.age)
    }

    @Test
    fun `invalid JSON cannot create a user`() {
        val e = assertThrows(ValidationException::class.java) {
            val decoded = Json.decodeFromString<User>("""{"name":"Ada Lovelace","email":"ada@example.com","age":3,"role":"ADMIN"}""")
            println(decoded)
        }
        assertEquals("age", e.result.errors.single().field)
    }

    @Test
    fun `copy with an invalid value throws`() {
        val user = User("Ada Lovelace", "ada@example.com", 36, "ADMIN")
        assertThrows(ValidationException::class.java) { user.copy(age = 500) }
    }
}
