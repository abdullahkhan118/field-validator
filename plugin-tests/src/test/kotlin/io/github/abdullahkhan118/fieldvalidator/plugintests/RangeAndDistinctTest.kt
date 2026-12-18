package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** One numeric type: annotation prefix, Kotlin type, and literal values around a `[lo, hi]` range. */
data class NumericCase(
    val prefix: String,
    val type: String,
    val lo: String,
    val hi: String,
    val belowLo: String,
    val aboveHi: String,
    val allowed: List<String>,
    val notAllowed: String,
) {
    override fun toString() = type
}

class RangeAndDistinctTest {

    companion object {
        @JvmStatic
        fun numericCases() = listOf(
            NumericCase("Int", "Int", "10", "20", "9", "21", listOf("1", "2", "3"), "4"),
            NumericCase("Long", "Long", "10L", "20L", "9L", "21L", listOf("1L", "2L", "3L"), "4L"),
            NumericCase("Double", "Double", "0.5", "1.5", "0.4999", "1.5001", listOf("0.5", "1.0"), "0.75"),
            NumericCase("Float", "Float", "0.5f", "1.5f", "0.4999f", "1.5001f", listOf("0.5f", "1.0f"), "0.75f"),
            NumericCase("Short", "Short", "10", "20", "9", "21", listOf("1", "2", "3"), "4"),
            NumericCase("Byte", "Byte", "10", "20", "9", "21", listOf("1", "2", "3"), "4"),
        )
    }

    private fun conv(c: NumericCase, literal: String) =
        if (c.type == "Short" || c.type == "Byte") "($literal).to${c.type}()" else literal

    @ParameterizedTest
    @MethodSource("numericCases")
    fun `range accepts min and max and rejects values just outside`(c: NumericCase) {
        val result = Harness.compileOk(
            """
            class C(@${c.prefix}Range(min = ${c.lo}, max = ${c.hi}) val v: ${c.type})
            fun atMin() = C(${conv(c, c.lo)})
            fun atMax() = C(${conv(c, c.hi)})
            fun belowMin() = C(${conv(c, c.belowLo)})
            fun aboveMax() = C(${conv(c, c.aboveHi)})
            """.trimIndent(),
        )
        result.assertValid("atMin")
        result.assertValid("atMax")
        assertEquals("C", result.assertViolation("belowMin").result.errors.single().className)
        assertEquals("v", result.assertViolation("aboveMax").result.errors.single().field)
    }

    @ParameterizedTest
    @MethodSource("numericCases")
    fun `distinct accepts listed values and rejects others`(c: NumericCase) {
        val values = c.allowed.joinToString()
        val result = Harness.compileOk(
            """
            class C(@${c.prefix}Distinct(values = [$values]) val v: ${c.type})
            fun good() = C(${conv(c, c.allowed.first())})
            fun bad() = C(${conv(c, c.notAllowed)})
            """.trimIndent(),
        )
        result.assertValid("good")
        assertEquals("v", result.assertViolation("bad").result.errors.single().field)
    }

    @ParameterizedTest
    @MethodSource("numericCases")
    fun `omitted bounds default to the full range`(c: NumericCase) {
        val result = Harness.compileOk(
            """
            class C(@${c.prefix}Range(min = ${c.lo}) val v: ${c.type})
            fun big() = C(${conv(c, c.hi)})
            fun small() = C(${conv(c, c.belowLo)})
            """.trimIndent(),
        )
        result.assertValid("big")
        result.assertViolation("small")
    }

    @ParameterizedTest
    @MethodSource("numericCases")
    fun `negative bounds are supported`(c: NumericCase) {
        val result = Harness.compileOk(
            """
            class C(@${c.prefix}Range(min = -${c.hi}, max = -${c.lo}) val v: ${c.type})
            fun good() = C(${conv(c, "-" + c.lo)})
            fun bad() = C(${conv(c, c.lo)})
            """.trimIndent(),
        )
        result.assertValid("good")
        result.assertViolation("bad")
    }

    @org.junit.jupiter.api.Test
    fun `NaN fails a double range`() {
        val result = Harness.compileOk(
            """
            class C(@DoubleRange(min = 0.0, max = 1.0) val v: Double)
            fun nan() = C(Double.NaN)
            """.trimIndent(),
        )
        result.assertViolation("nan")
    }
}
