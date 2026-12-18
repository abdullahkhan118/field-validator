package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** `BigInteger` / `BigDecimal` support and `@Digits`. */
class BigNumbersTest {

    private val imports = "import java.math.BigDecimal\nimport java.math.BigInteger\n"

    @Test
    fun `Range, OneOf and sign checks accept BigInteger`() {
        val result = Harness.compileOk(
            imports + """
            class C(@Range(min = 1, max = 10) val r: BigInteger, @OneOf(integers = [2, 4]) val o: BigInteger, @Positive val p: BigInteger)
            fun ok() = C(BigInteger.TEN, BigInteger.valueOf(4), BigInteger.ONE)
            fun huge() = C(BigInteger("100000000000000000000000"), BigInteger.TWO, BigInteger.ONE)
            fun notListed() = C(BigInteger.ONE, BigInteger.ONE, BigInteger.ONE)
            fun zero() = C(BigInteger.ONE, BigInteger.TWO, BigInteger.ZERO)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("C.r: must be in 1..10", result.assertViolation("huge").message)
        assertEquals("C.o: must be one of [2, 4]", result.assertViolation("notListed").message)
        assertEquals("C.p: must be positive", result.assertViolation("zero").message)
    }

    @Test
    fun `DecimalRange compares BigDecimal exactly with the bound's decimal text`() {
        val result = Harness.compileOk(
            imports + """
            class Price(@DecimalRange(min = 0.1, max = 99.99) val amount: BigDecimal)
            class Open(@DecimalRange(min = 0.0, minInclusive = false) val amount: BigDecimal)
            fun atMin() = Price(BigDecimal("0.1"))
            fun atMax() = Price(BigDecimal("99.990"))
            fun justBelow() = Price(BigDecimal("0.0999999999999999999999"))
            fun justAbove() = Price(BigDecimal("99.9900000000000000001"))
            fun zero() = Open(BigDecimal.ZERO)
            fun tiny() = Open(BigDecimal("0.000000000000000000001"))
            """.trimIndent(),
        )
        result.assertValid("atMin")
        result.assertValid("atMax")
        assertEquals("Price.amount: must be in [0.1, 99.99]", result.assertViolation("justBelow").message)
        result.assertViolation("justAbove")
        assertEquals("Open.amount: must be greater than 0.0", result.assertViolation("zero").message)
        result.assertValid("tiny")
    }

    @Test
    fun `OneOf decimals compares BigDecimal numerically`() {
        val result = Harness.compileOk(
            imports + """
            class C(@OneOf(decimals = [0.5, 1.5]) val v: BigDecimal, @NegativeOrZero val n: BigDecimal)
            fun ok() = C(BigDecimal("1.50"), BigDecimal("-0.01"))
            fun bad() = C(BigDecimal("1.4"), BigDecimal.ZERO)
            fun positive() = C(BigDecimal("0.5"), BigDecimal("0.01"))
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("C.v: must be one of [0.5, 1.5]", result.assertViolation("bad").message)
        assertEquals("C.n: must be negative or zero", result.assertViolation("positive").message)
    }

    @Test
    fun `Digits limits integer and fraction digits, ignoring trailing zeros`() {
        val result = Harness.compileOk(
            imports + """
            class Amount(@Digits(integer = 6, fraction = 2) val value: BigDecimal)
            class Code(@Digits(integer = 4) val value: Int, @Digits(integer = 3) val big: BigInteger?)
            fun ok() = Amount(BigDecimal("999999.99"))
            fun trailingZeros() = Amount(BigDecimal("12.5000"))
            fun negative() = Amount(BigDecimal("-123.45"))
            fun tooManyFraction() = Amount(BigDecimal("1.234"))
            fun tooManyInteger() = Amount(BigDecimal("1000000"))
            fun codeOk() = Code(9999, null)
            fun codeTooLong() = Code(10000, null)
            fun bigTooLong() = Code(1, BigInteger("1000"))
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertValid("trailingZeros")
        result.assertValid("negative")
        assertEquals("Amount.value: must have at most 6 integer and 2 fraction digits", result.assertViolation("tooManyFraction").message)
        result.assertViolation("tooManyInteger")
        result.assertValid("codeOk")
        assertEquals("Code.value: must have at most 4 digits", result.assertViolation("codeTooLong").message)
        assertEquals("Code.big: must have at most 3 digits", result.assertViolation("bigTooLong").message)
    }

    @Test
    fun `Digits arguments and types are checked at compile time`() {
        Harness.assertCompileError("class A(@Digits(integer = -1) val v: Int)", "@Digits integer (-1) must not be negative")
        Harness.assertCompileError("class A(@Digits(integer = 3) val v: Double)", "@Digits applies to Byte, Short, Int, Long, BigInteger or BigDecimal")
        Harness.assertCompileError("class A(@Range(min = 1) val v: java.math.BigDecimal)", "@Range applies to Byte, Short, Int, Long or BigInteger")
    }
}
