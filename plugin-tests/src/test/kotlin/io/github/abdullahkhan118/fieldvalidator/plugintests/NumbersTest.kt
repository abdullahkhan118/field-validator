package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** A numeric type and literals of that type: converting `(5).toShort()` etc. is done by [lit]. */
data class NumberType(val name: String, val isDecimal: Boolean) {
    fun lit(n: String): String = when (name) {
        "Short", "Byte" -> "($n).to$name()"
        "Long" -> "${n}L"
        "Float" -> "${n}f"
        "Double" -> n
        else -> n
    }
    override fun toString() = name
}

class NumbersTest {

    companion object {
        @JvmStatic fun integral() = listOf("Int", "Long", "Short", "Byte").map { NumberType(it, false) }
        @JvmStatic fun decimal() = listOf("Double", "Float").map { NumberType(it, true) }
        @JvmStatic fun all() = integral() + decimal()
    }

    @ParameterizedTest
    @MethodSource("integral")
    fun `Range accepts min and max and rejects values just outside`(t: NumberType) {
        val result = Harness.compileOk(
            """
            class C(@Range(min = 10, max = 20) val v: ${t.name})
            fun atMin() = C(${t.lit("10")})
            fun atMax() = C(${t.lit("20")})
            fun belowMin() = C(${t.lit("9")})
            fun aboveMax() = C(${t.lit("21")})
            """.trimIndent(),
        )
        result.assertValid("atMin")
        result.assertValid("atMax")
        assertEquals("C.v: must be in 10..20", result.assertViolation("belowMin").message)
        assertEquals("v", result.assertViolation("aboveMax").result.errors.single().field)
    }

    @ParameterizedTest
    @MethodSource("integral")
    fun `Range with one bound means at least or at most`(t: NumberType) {
        val result = Harness.compileOk(
            """
            class AtLeast(@Range(min = 5) val v: ${t.name})
            class AtMost(@Range(max = 5) val v: ${t.name})
            fun ok1() = AtLeast(${t.lit("100")})
            fun bad1() = AtLeast(${t.lit("4")})
            fun ok2() = AtMost(${t.lit("-100")})
            fun bad2() = AtMost(${t.lit("6")})
            """.trimIndent(),
        )
        result.assertValid("ok1"); result.assertValid("ok2")
        assertEquals("AtLeast.v: must be at least 5", result.assertViolation("bad1").message)
        assertEquals("AtMost.v: must be at most 5", result.assertViolation("bad2").message)
    }

    @ParameterizedTest
    @MethodSource("integral")
    fun `OneOf integers accepts listed values`(t: NumberType) {
        val result = Harness.compileOk(
            """
            class C(@OneOf(integers = [1, 2, 3]) val v: ${t.name})
            fun good() = C(${t.lit("2")})
            fun bad() = C(${t.lit("4")})
            """.trimIndent(),
        )
        result.assertValid("good")
        assertEquals("C.v: must be one of [1, 2, 3]", result.assertViolation("bad").message)
    }

    @ParameterizedTest
    @MethodSource("decimal")
    fun `DecimalRange honours inclusive and exclusive bounds`(t: NumberType) {
        val result = Harness.compileOk(
            """
            class C(@DecimalRange(min = 0.5, max = 1.5, minInclusive = false) val v: ${t.name})
            fun atMin() = C(${t.lit("0.5")})
            fun justAbove() = C(${t.lit("0.5001")})
            fun atMax() = C(${t.lit("1.5")})
            fun aboveMax() = C(${t.lit("1.5001")})
            fun nan() = C(${t.name}.NaN)
            """.trimIndent(),
        )
        result.assertValid("justAbove")
        result.assertValid("atMax")
        assertEquals("C.v: must be in (0.5, 1.5]", result.assertViolation("atMin").message)
        result.assertViolation("aboveMax")
        result.assertViolation("nan")
    }

    @ParameterizedTest
    @MethodSource("decimal")
    fun `OneOf decimals accepts listed values`(t: NumberType) {
        val result = Harness.compileOk(
            """
            class C(@OneOf(decimals = [0.1, 0.5]) val v: ${t.name})
            fun good() = C(${t.lit("0.1")})
            fun bad() = C(${t.lit("0.2")})
            """.trimIndent(),
        )
        result.assertValid("good")
        result.assertViolation("bad")
    }

    @ParameterizedTest
    @MethodSource("all")
    fun `sign constraints on every numeric type`(t: NumberType) {
        val result = Harness.compileOk(
            """
            class P(@Positive val v: ${t.name})
            class PZ(@PositiveOrZero val v: ${t.name})
            class N(@Negative val v: ${t.name})
            class NZ(@NegativeOrZero val v: ${t.name})
            class Z(@NonZero val v: ${t.name})
            fun p(v: ${t.name}) = P(v)
            fun pz(v: ${t.name}) = PZ(v)
            fun n(v: ${t.name}) = N(v)
            fun nz(v: ${t.name}) = NZ(v)
            fun z(v: ${t.name}) = Z(v)
            """.trimIndent(),
        )
        val one = when (t.name) { "Long" -> 1L; "Short" -> 1.toShort(); "Byte" -> 1.toByte(); "Double" -> 1.0; "Float" -> 1f; else -> 1 }
        val zero = when (t.name) { "Long" -> 0L; "Short" -> 0.toShort(); "Byte" -> 0.toByte(); "Double" -> 0.0; "Float" -> 0f; else -> 0 }
        val minusOne = when (t.name) { "Long" -> -1L; "Short" -> (-1).toShort(); "Byte" -> (-1).toByte(); "Double" -> -1.0; "Float" -> -1f; else -> -1 }
        result.assertValid("p", one); result.assertViolation("p", zero); result.assertViolation("p", minusOne)
        result.assertValid("pz", zero); result.assertValid("pz", one); result.assertViolation("pz", minusOne)
        result.assertValid("n", minusOne); result.assertViolation("n", zero); result.assertViolation("n", one)
        result.assertValid("nz", zero); result.assertValid("nz", minusOne); result.assertViolation("nz", one)
        result.assertValid("z", one); result.assertValid("z", minusOne); result.assertViolation("z", zero)
        assertEquals("P.v: must be positive", result.assertViolation("p", zero).message)
    }

    @Test
    fun `NaN fails a positive check`() {
        val result = Harness.compileOk("class P(@Positive val v: Double)\nfun nan() = P(Double.NaN)")
        result.assertViolation("nan")
    }

    @Test
    fun `negative bounds are supported`() {
        val result = Harness.compileOk(
            """
            class C(@Range(min = -20, max = -10) val v: Int, @DecimalRange(min = -2.5, max = -1.5) val d: Double)
            fun good() = C(-15, -2.0)
            fun badInt() = C(-5, -2.0)
            fun badDecimal() = C(-15, 0.0)
            """.trimIndent(),
        )
        result.assertValid("good")
        assertEquals("v", result.assertViolation("badInt").result.errors.single().field)
        assertEquals("d", result.assertViolation("badDecimal").result.errors.single().field)
    }
}
