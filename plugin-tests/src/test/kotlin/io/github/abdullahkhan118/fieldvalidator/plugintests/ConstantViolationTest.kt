package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.KotlinCompilation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A constant argument that violates a constraint is a warning at the argument (the call always throws). */
class ConstantViolationTest {

    private val preludeLines = Harness.preludeLineCount()

    private fun warnings(source: String): List<String> {
        val result = Harness.compile(source)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        return result.messages.lines().filter { it.startsWith("w: ") && it.contains("violates") }
    }

    @Test
    fun `literal arguments that break a constraint are reported at the argument`() {
        val warnings = warnings(
            """
            class User(@Range(min = 18) val age: Int, @Email val email: String, @OneOf(strings = ["A", "B"]) val role: String = "A")
            fun make() = User(
                age = 5,
                email = "nope",
                role = "C",
            )
            """.trimIndent(),
        )
        assertEquals(3, warnings.size, warnings.joinToString("\n"))
        assertTrue(warnings[0].contains("T.kt:${preludeLines + 3}:11 "), warnings[0])
        assertTrue(warnings[0].contains("This value violates @Range (must be at least 18)"), warnings[0])
        assertTrue(warnings[1].contains("@Email (must be a valid email address)"), warnings[1])
        assertTrue(warnings[2].contains("@OneOf(strings) (must be one of [A, B])"), warnings[2])
    }

    @Test
    fun `valid literals, variables and functions calls are not reported`() {
        val warnings = warnings(
            """
            class User(@Range(min = 18) val age: Int, @NotBlank val name: String)
            fun send(@Positive amount: Double, @Size(max = 3) code: String) = amount
            fun ok(n: Int) = listOf(User(30, "Ada"), User(n, "Ada"), User(-1 + n, "x"))
            fun call() = send(-2.5, "ABCD")
            """.trimIndent(),
        )
        assertEquals(2, warnings.size, warnings.joinToString("\n"))
        assertTrue(warnings.any { it.contains("@Positive (must be positive)") })
        assertTrue(warnings.any { it.contains("@Size (length must be at most 3)") })
    }

    @Test
    fun `the warning can be suppressed by name`() {
        assertEquals(
            emptyList<String>(),
            warnings("class A(@Positive val n: Int)\n@Suppress(\"CONSTANT_VIOLATES_CONSTRAINT\") fun t() = A(0)"),
        )
    }
}
