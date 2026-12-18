package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

/** The guarantee must hold regardless of which plugin's IR extension runs first (see design notes). */
class SerializationTest {

    private val source = """
        import kotlinx.serialization.Serializable
        import kotlinx.serialization.json.Json

        @Serializable
        data class User(
            @Pattern("[A-Za-z ]{2,32}") val name: String,
            @Range(min = 18, max = 150) private val age: Int,
            @OneOf(strings = ["ADMIN", "USER"]) val role: String = "USER",
        ) { fun age() = age }

        fun valid() = Json.decodeFromString<User>(${"\"\"\""}{"name":"Ada Lovelace","age":36}${"\"\"\""})
        fun badAge() = Json.decodeFromString<User>(${"\"\"\""}{"name":"Ada Lovelace","age":7}${"\"\"\""})
        fun badName() = Json.decodeFromString<User>(${"\"\"\""}{"name":"1","age":36}${"\"\"\""})
        fun badDefaultOverride() = Json.decodeFromString<User>(${"\"\"\""}{"name":"Ada","age":36,"role":"ROOT"}${"\"\"\""})
        fun direct() = User("Ada", 99, "USER")
        fun directBad() = User("Ada", 7, "USER")
    """.trimIndent()

    @ParameterizedTest
    @EnumSource(value = PluginOrder::class, names = ["SERIALIZATION_FIRST", "OURS_FIRST"])
    fun `decoding invalid JSON throws and valid JSON works in both plugin orders`(order: PluginOrder) {
        val result = Harness.compileOk(source, order)
        result.assertValid("valid")
        result.assertValid("direct")
        result.assertViolation("directBad")
        assertEquals("age", result.assertViolation("badAge").result.errors.single().field)
        assertEquals("name", result.assertViolation("badName").result.errors.single().field)
        assertEquals("role", result.assertViolation("badDefaultOverride").result.errors.single().field)
    }
}
