package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * A failed validation reports the line of the annotation that was violated, so the stack-trace link in the
 * IDE console jumps straight to it (no plugin or setting needed).
 */
class SourcePositionTest {

    private val offset = Harness.preludeLineCount()

    private fun frame(e: Throwable, method: String) =
        e.stackTrace.first { it.methodName == method }

    @Test
    fun `constructor property violations point at the violated annotation`() {
        val result = Harness.compileOk(
            """
            class User(
                @Range(min = 18) val age: Int,
                @NotBlank val name: String,
                @Size(max = 2) val tags: List<String>,
            )
            fun badAge() = User(7, "x", emptyList())
            fun badName() = User(30, " ", emptyList())
            fun badTags() = User(30, "x", listOf("a", "b", "c"))
            """.trimIndent(),
        )
        val age = frame(result.assertViolation("badAge"), "\$validateConstructorProperties")
        assertEquals("T.kt", age.fileName)
        assertEquals(offset + 2, age.lineNumber, "age violation must point at the @Range line")
        assertEquals(offset + 3, frame(result.assertViolation("badName"), "\$validateConstructorProperties").lineNumber)
        assertEquals(offset + 4, frame(result.assertViolation("badTags"), "\$validateConstructorProperties").lineNumber)
    }

    @Test
    fun `setter, plain parameter and function violations point at their annotations`() {
        val result = Harness.compileOk(
            """
            class Box(@Range(min = 1) plain: Int) {
                @Range(max = 5)
                var n: Int = 3
            }
            fun register(
                @NotBlank handle: String,
            ) = handle
            fun badSetter() = Box(1).also { it.n = 99 }
            fun badPlain() = Box(0)
            fun badFunction() = register(" ")
            """.trimIndent(),
        )
        val setter = result.assertViolation("badSetter").stackTrace.first { it.methodName == "setN" }
        assertEquals(offset + 2, setter.lineNumber, "the setter check must point at the @Range line of n")
        assertEquals(offset + 1, frame(result.assertViolation("badPlain"), "<init>").lineNumber)
        assertEquals(offset + 6, frame(result.assertViolation("badFunction"), "register").lineNumber)
    }
}
