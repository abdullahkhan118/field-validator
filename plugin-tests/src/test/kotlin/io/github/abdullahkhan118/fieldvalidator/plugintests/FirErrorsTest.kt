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
            "class A(\n    @Range(min = 1) val s: String,\n)",
            line = 2, column = 5, text = "@Range applies to Byte, Short, Int, Long or BigInteger",
        )
    }

    @Test
    fun `string annotation on an Int is an error at the annotation`() {
        assertErrorAt(
            "class A(\n    @Pattern(\"a\") val n: Int,\n)",
            line = 2, column = 5, text = "@Pattern applies to String or CharSequence",
        )
    }

    @Test
    fun `mismatch is also detected on property and field use-site targets`() {
        assertErrorAt(
            "class A(\n    @property:DecimalRange(min = 1.0) val n: Int,\n)",
            line = 2, column = 5, text = "@DecimalRange applies to Float, Double or BigDecimal",
        )
        assertErrorAt(
            "class A(\n    @field:Positive val s: String,\n)",
            line = 2, column = 5, text = "@Positive applies to a number",
        )
    }

    @Test
    fun `collection constraints reject numbers and temporal constraints reject strings`() {
        assertErrorAt("class A(\n    @Size(max = 3) val n: Int,\n)", line = 2, column = 5, text = "@Size applies to a String, Collection, Map or array")
        assertErrorAt("class A(\n    @Past val s: String,\n)", line = 2, column = 5, text = "@Past applies to LocalDate")
        assertErrorAt("class A(\n    @AssertTrue val n: Int,\n)", line = 2, column = 5, text = "@AssertTrue applies to Boolean")
    }

    @Test
    fun `OneOf needs exactly one parameter that matches the property type`() {
        assertErrorAt("class A(\n    @OneOf(integers = [1, 2]) val s: String,\n)", line = 2, column = 5, text = "@OneOf(integers) applies to Byte, Short, Int, Long or BigInteger")
        assertErrorAt("class A(\n    @OneOf(strings = [\"a\"]) val n: Int,\n)", line = 2, column = 5, text = "@OneOf(strings) applies to String or CharSequence")
        assertErrorAt("class A(\n    @OneOf(decimals = [1.5]) val n: Int,\n)", line = 2, column = 5, text = "@OneOf(decimals) applies to Float, Double or BigDecimal")
        assertErrorAt("class A(\n    @OneOf val s: String,\n)", line = 2, column = 5, text = "@OneOf needs exactly one of strings, integers or decimals")
        assertErrorAt("class A(\n    @OneOf(strings = [\"a\"], integers = [1]) val s: String,\n)", line = 2, column = 5, text = "needs exactly one of")
    }

    @Test
    fun `OneOf integers and decimals can be empty-checked too`() {
        assertErrorAt("class A(\n    @OneOf(decimals = []) val d: Double,\n)", line = 2, column = 5, text = "@OneOf(decimals) needs at least one allowed value")
    }

    @Test
    fun `NotEmpty and NotBlank reject nullable types`() {
        assertErrorAt("class A(\n    @NotBlank val s: String?,\n)", line = 2, column = 5, text = "@NotBlank contradicts a nullable type")
        assertErrorAt("class A(\n    @NotEmpty val l: List<String>?,\n)", line = 2, column = 5, text = "@NotEmpty contradicts a nullable type")
    }

    @Test
    fun `invalid Size and FixedSize arguments are errors`() {
        assertErrorAt("class A(\n    @Size(min = 5, max = 2) val s: String,\n)", line = 2, column = 5, text = "@Size min (5) is greater than max (2)")
        assertErrorAt("class A(\n    @Size(min = -1) val s: String,\n)", line = 2, column = 5, text = "must not be negative")
        assertErrorAt("class A(\n    @FixedSize(-2) val s: String,\n)", line = 2, column = 5, text = "must not be negative")
    }

    @Test
    fun `an unsatisfiable decimal range with an exclusive bound is an error`() {
        assertErrorAt(
            "class A(\n    @DecimalRange(min = 1.0, max = 1.0, maxInclusive = false) val d: Double,\n)",
            line = 2, column = 5, text = "a bound is exclusive",
        )
    }

    @Test
    fun `nullable types are accepted`() {
        Harness.compileOk("class A(@Range(min = 1) val n: Int?, @Pattern(\"a\") val s: String?, @Size(max = 2) val l: List<Int>?)")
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
            "class A(\n    @Range(min = 10, max = 5) val n: Int,\n)",
            line = 2, column = 5, text = "min (10) is greater than max (5)",
        )
        assertErrorAt(
            "class A(\n    @DecimalRange(min = 1.5, max = 0.5) val n: Double,\n)",
            line = 2, column = 5, text = "min (1.5) is greater than max (0.5)",
        )
    }

    @Test
    fun `min equal to max and negative ranges are fine`() {
        Harness.compileOk("class A(@Range(min = 5, max = 5) val a: Int, @Range(min = -9L, max = -1L) val b: Long, @DecimalRange(min = 1.0, max = 1.0) val c: Double)")
    }

    @Test
    fun `empty OneOf is an error`() {
        assertErrorAt(
            "class A(\n    @OneOf(strings = []) val s: String,\n)",
            line = 2, column = 5, text = "at least one allowed value",
        )
        assertErrorAt(
            "class A(\n    @OneOf(integers = []) val n: Int,\n)",
            line = 2, column = 5, text = "at least one allowed value",
        )
    }

    @Test
    fun `properties without a field are errors`() {
        assertErrorAt(
            "class A {\n    @Range(min = 1) val computed: Int get() = 5\n}",
            line = 2, column = 5, text = "has no backing field",
        )
        assertErrorAt(
            "class A {\n    @Positive val lazyValue: Int by lazy { 5 }\n}",
            line = 2, column = 5, text = "delegated property has no field",
        )
        assertErrorAt(
            "@Positive val topLevel: Int = 5",
            line = 1, column = 1, text = "not top-level ones",
        )
        assertErrorAt(
            "abstract class A {\n    @field:Positive abstract val n: Int\n}",
            line = 2, column = 5, text = "has no backing field",
        )
    }

    @Test
    fun `body properties with a field are valid targets`() {
        Harness.compileOk(
            """
            class A {
                @Range(min = 1) val withInitializer: Int = 5
                @field:Size(max = 3) var tags: List<String> = emptyList()
                @NotBlank lateinit var name: String
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `a wrong type on a body property is reported at the annotation`() {
        assertErrorAt(
            "class A {\n    @Pattern(\"a\") val n: Int = 5\n}",
            line = 2, column = 5, text = "@Pattern applies to String or CharSequence",
        )
    }

    @Test
    fun `constraint on an abstract or interface function parameter is an error`() {
        assertErrorAt(
            "interface Service {\n    fun save(@Range(min = 1) id: Int)\n}",
            line = 2, column = 14, text = "abstract or interface function without a body",
        )
        assertErrorAt(
            "abstract class Base {\n    abstract fun save(@Range(min = 1) id: Int)\n}",
            line = 2, column = 23, text = "abstract or interface function without a body",
        )
    }

    @Test
    fun `functions, local functions and secondary constructors are valid targets`() {
        Harness.compileOk(
            """
            fun top(@Range(min = 1) n: Int) = n
            class A(val x: Int) {
                constructor(@Range(min = 1) y: Long) : this(y.toInt())
                fun member(@Size(max = 2) s: String) = s
            }
            interface I { fun withBody(@Positive n: Int): Int = n }
            fun outer(): Int {
                fun local(@Range(max = 5) n: Int) = n
                return local(1)
            }
            """.trimIndent(),
        )
    }
}
