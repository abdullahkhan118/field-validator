package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.KotlinCompilation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Compile errors from the FIR checkers. Each must point at the annotation, not at the whole class. */
class FirErrorsTest {

    /** Number of lines [Harness] prepends to every snippet, so tests can assert real source positions. */
    private val preludeLines = Harness.preludeLineCount()

    /** Asserts exactly one error line mentioning [text], located on snippet line [line] (1-based) at [column]. */
    private fun assertErrorAt(source: String, line: Int, column: Int, text: String) {
        val result = Harness.compile(source)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, result.messages)
        val errors = result.messages.lines().filter { it.startsWith("e: ") }
        val matching = errors.filter { it.contains(text) }
        assertTrue(matching.isNotEmpty(), "expected an error containing \"$text\" but got:\n${result.messages}")
        assertTrue(
            matching.all { it.contains("T.kt:${preludeLines + line}:$column ") },
            "expected position T.kt:${preludeLines + line}:$column in:\n${matching.joinToString("\n")}",
        )
        assertEquals(1, matching.distinct().size, "the error must be reported once:\n${matching.joinToString("\n")}")
    }

    @Test
    fun `numeric annotation on a String is an error at the annotation`() {
        assertErrorAt(
            "class A(\n    @IntRange(min = 1) val s: String,\n)",
            line = 2, column = 5, text = "applies to Int properties",
        )
    }

    @Test
    fun `string annotation on an Int is an error at the annotation`() {
        assertErrorAt(
            "class A(\n    @Pattern(\"a\") val n: Int,\n)",
            line = 2, column = 5, text = "applies to String properties",
        )
    }

    @Test
    fun `mismatch is also detected on property and field use-site targets`() {
        assertErrorAt(
            "class A(\n    @property:LongRange(min = 1) val n: Int,\n)",
            line = 2, column = 5, text = "applies to Long properties",
        )
        assertErrorAt(
            "class A(\n    @field:DoubleRange(min = 1.0) val n: Int,\n)",
            line = 2, column = 5, text = "applies to Double properties",
        )
    }

    @Test
    fun `nullable types are accepted`() {
        Harness.compileOk("class A(@IntRange(min = 1) val n: Int?, @Pattern(\"a\") val s: String?)")
    }

    @Test
    fun `invalid regex is an error with the regex problem`() {
        assertErrorAt(
            "class A(\n    @Pattern(\"[a-\") val s: String,\n)",
            line = 2, column = 5, text = "Invalid regular expression",
        )
    }

    @Test
    fun `valid regex compiles`() {
        Harness.compileOk("class A(@Pattern(\"[A-Za-z]{2,32}\") val s: String)")
    }

    @Test
    fun `min greater than max is an error`() {
        assertErrorAt(
            "class A(\n    @IntRange(min = 10, max = 5) val n: Int,\n)",
            line = 2, column = 5, text = "min (10) is greater than max (5)",
        )
        assertErrorAt(
            "class A(\n    @DoubleRange(min = 1.5, max = 0.5) val n: Double,\n)",
            line = 2, column = 5, text = "min (1.5) is greater than max (0.5)",
        )
    }

    @Test
    fun `min equal to max and negative ranges are fine`() {
        Harness.compileOk("class A(@IntRange(min = 5, max = 5) val a: Int, @LongRange(min = -9L, max = -1L) val b: Long)")
    }

    @Test
    fun `empty Distinct is an error`() {
        assertErrorAt(
            "class A(\n    @Distinct(values = []) val s: String,\n)",
            line = 2, column = 5, text = "at least one allowed value",
        )
        assertErrorAt(
            "class A(\n    @IntDistinct(values = []) val n: Int,\n)",
            line = 2, column = 5, text = "at least one allowed value",
        )
    }

    @Test
    fun `constraint on a property declared in the class body is an error`() {
        assertErrorAt(
            "class A {\n    @field:IntRange(min = 1) val n: Int = 5\n}",
            line = 2, column = 5, text = "only supported on primary constructor parameters",
        )
    }

    @Test
    fun `constraint on a function or secondary constructor parameter is an error`() {
        assertErrorAt(
            "fun f(@IntRange(min = 1) n: Int) = n",
            line = 1, column = 7, text = "only supported on primary constructor parameters",
        )
        assertErrorAt(
            "class A(val x: Int) {\n    constructor(@IntRange(min = 1) y: Long) : this(y.toInt())\n}",
            line = 2, column = 17, text = "only supported on primary constructor parameters",
        )
    }
}
