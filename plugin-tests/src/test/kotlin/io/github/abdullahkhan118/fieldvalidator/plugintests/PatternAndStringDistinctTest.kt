package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Test

class PatternAndStringDistinctTest {

    @Test
    fun `pattern must match the whole string, not just a part of it`() {
        val result = Harness.compileOk(
            """
            class C(@Pattern("[a-z]+") val s: String)
            fun full() = C("abc")
            fun partial() = C("abc123")
            fun empty() = C("")
            """.trimIndent(),
        )
        result.assertValid("full")
        result.assertViolation("partial")
        result.assertViolation("empty")
    }

    @Test
    fun `pattern with escapes and quantifiers`() {
        val result = Harness.compileOk(
            """
            class Email(@Pattern("[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}") val value: String)
            fun ok() = Email("ada@example.com")
            fun bad() = Email("not-an-email")
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertViolation("bad")
    }

    @Test
    fun `string distinct is case sensitive`() {
        val result = Harness.compileOk(
            """
            class C(@OneOf(strings = ["ADMIN", "USER"]) val role: String)
            fun ok() = C("ADMIN")
            fun lower() = C("admin")
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertViolation("lower")
    }

    @Test
    fun `several constraints on one property run in declaration order`() {
        val result = Harness.compileOk(
            """
            class C(@Pattern("[a-z]+", message = "letters only") @OneOf(strings = ["abc", "xyz"], message = "unknown code") val s: String)
            fun both() = C("123")
            fun second() = C("def")
            fun ok() = C("abc")
            """.trimIndent(),
        )
        result.assertValid("ok")
        org.junit.jupiter.api.Assertions.assertEquals("C.s: letters only", result.assertViolation("both").message)
        org.junit.jupiter.api.Assertions.assertEquals("C.s: unknown code", result.assertViolation("second").message)
    }
}
