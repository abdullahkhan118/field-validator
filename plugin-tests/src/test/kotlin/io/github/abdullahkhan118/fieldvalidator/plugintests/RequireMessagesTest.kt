package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.KotlinCompilation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** `requireMessages=true`: every constraint annotation needs a non-blank message, else a compile error at it. */
class RequireMessagesTest {

    private val preludeLines = Harness.preludeLineCount()

    private fun errors(source: String): List<String> {
        val result = Harness.compile(source, requireMessages = true)
        return result.messages.lines().filter { it.startsWith("e: ") }
    }

    @Test
    fun `messages stay optional by default`() {
        val result = Harness.compile("class A(@Range(min = 1) val n: Int)")
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
    }

    @Test
    fun `a constraint without a message is an error at the annotation`() {
        val errors = errors("class A(\n    @Range(min = 1) val n: Int,\n)")
        assertEquals(1, errors.size, errors.joinToString("\n"))
        assertTrue(errors.single().contains("T.kt:${preludeLines + 2}:5 "), errors.single())
        assertTrue(errors.single().contains("@Range needs a message"), errors.single())
        assertTrue(errors.single().contains("fieldvalidator.requireMessages"), errors.single())
    }

    @Test
    fun `blank and empty messages count as missing`() {
        val errors = errors("class A(\n    @NotBlank(message = \"\") val a: String,\n    @Email(message = \"  \") val b: String,\n)")
        assertEquals(2, errors.size, errors.joinToString("\n"))
        assertTrue(errors.any { it.contains("@NotBlank needs a message") })
        assertTrue(errors.any { it.contains("@Email needs a message") })
    }

    @Test
    fun `every place a constraint can go is covered`() {
        val errors = errors(
            """
            class A(@Positive plain: Int, @Positive val property: Int, @field:Positive var field: Int) {
                @Positive var body: Int = 1
                fun f(@Positive p: Int) = p
                constructor(@Positive s: Long) : this(1, 1, 1)
            }
            fun top(@Positive p: Int) = p
            """.trimIndent(),
        )
        assertEquals(7, errors.size, errors.joinToString("\n"))
        assertTrue(errors.all { it.contains("@Positive needs a message") })
    }

    @Test
    fun `constraints with messages compile and the message is used`() {
        val source = """
            class A(@Range(min = 1, message = "Pick at least one") val n: Int, @OneOf(strings = ["a"], message = "Unknown kind") val k: String)
            fun make() = A(0, "a")
        """.trimIndent()
        val result = Harness.compile(source, requireMessages = true)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        with(Harness) { assertEquals("A.n: Pick at least one", result.assertViolation("make").message) }
    }

    @Test
    fun `other errors are still reported first`() {
        val errors = errors("class A(@Range(min = 1) val s: String)")
        assertTrue(errors.single().contains("@Range applies to Byte, Short, Int, Long or BigInteger"), errors.joinToString("\n"))
    }
}
