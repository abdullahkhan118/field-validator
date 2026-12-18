package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** `collectAllViolations=true`: every check runs and all violations are thrown together. */
class CollectAllTest {

    private fun compile(source: String, collectAll: Boolean = true): JvmCompilationResult {
        val result = Harness.compile(source, collectAll = collectAll)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        return result
    }

    private val user = """
        class User(@Range(min = 18) val age: Int, @Email val email: String, @Size(min = 3) @Pattern("[a-z]+") val name: String)
        fun bad() = User(5, "nope", "A")
        fun good() = User(30, "a@b.co", "ada")
    """.trimIndent()

    @Test
    fun `every violation of an object is reported at once`() {
        val result = compile(user)
        result.assertValid("good")
        val errors = result.assertViolation("bad").result.errors.map { it.toString() }
        assertEquals(
            listOf(
                "User.age: must be at least 18",
                "User.email: must be a valid email address",
                "User.name: length must be at least 3",
                "User.name: does not match pattern '[a-z]+'",
            ),
            errors,
        )
    }

    @Test
    fun `fail-fast stays the default`() {
        val result = compile(user, collectAll = false)
        assertEquals(listOf("User.age: must be at least 18"), result.assertViolation("bad").result.errors.map { it.toString() })
    }

    @Test
    fun `function parameters, setters and plain parameters collect too`() {
        val result = compile(
            """
            fun transfer(@NotBlank from: String, @Positive amount: Int) = amount
            class Account(@Range(min = 5) @OneOf(integers = [5, 10]) var balance: Int)
            class Plain(@Positive a: Int, @Positive b: Int) { val sum = a + b }
            fun badCall() = transfer(" ", 0)
            fun badPlain() = Plain(0, -1)
            fun badSet(): Account { val a = Account(5); a.balance = 7; return a }
            fun badSetBoth(): Account { val a = Account(5); a.balance = 3; return a }
            """.trimIndent(),
        )
        assertEquals(listOf("from", "amount"), result.assertViolation("badCall").result.errors.map { it.field })
        assertEquals(listOf("a", "b"), result.assertViolation("badPlain").result.errors.map { it.field })
        assertEquals(1, result.assertViolation("badSet").result.errors.size)
        assertEquals(2, result.assertViolation("badSetBoth").result.errors.size)
    }

    @Test
    fun `body properties are checked with all their violations after construction`() {
        val result = compile(
            """
            class Settings(@NotBlank val label: String) {
                @Range(min = 1, max = 10) var retries: Int = 0
                @Positive val timeout: Int = -1
            }
            fun bad() = Settings("ok")
            """.trimIndent(),
        )
        assertEquals(listOf("retries", "timeout"), result.assertViolation("bad").result.errors.map { it.field })
    }

    @Test
    fun `valid objects work normally and nothing leaks between objects`() {
        val result = compile(user + "\nfun both(): String { runCatching { bad() }; return good().name }")
        assertEquals("ada", result.call("both"))
    }
}
