package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** `@Check` rules across properties. */
class RulesTest {

    private val booking = """
        class Booking(val start: Int, var end: Int) {
            @Check(message = "end must not be before start")
            private fun datesInOrder() = end >= start
        }
        fun ok() = Booking(1, 2)
        fun bad() = Booking(3, 2)
        fun copyBad() = Booking(1, 2).let { Booking(it.start, 0) }
        fun setBad(): Int { val b = Booking(1, 5); runCatching { b.end = 0 }; return b.end }
        fun setOk(): Int { val b = Booking(1, 5); b.end = 9; return b.end }
    """.trimIndent()

    @Test
    fun `a rule runs at construction and names the function`() {
        val result = Harness.compileOk(booking)
        result.assertValid("ok")
        assertEquals("Booking.datesInOrder: end must not be before start", result.assertViolation("bad").message)
        result.assertViolation("copyBad")
    }

    @Test
    fun `a failed assignment is undone`() {
        val result = Harness.compileOk(booking)
        assertEquals(5, result.call("setBad"))
        assertEquals(9, result.call("setOk"))
    }

    @Test
    fun `default message and body properties`() {
        val result = Harness.compileOk(
            """
            class Range2(val lo: Int) {
                var hi: Int = lo + 1
                @Check fun ordered() = hi > lo
            }
            fun bad(): Range2 { val r = Range2(1); r.hi = 0; return r }
            """.trimIndent(),
        )
        assertEquals("Range2.ordered: is not satisfied", result.assertViolation("bad").message)
    }

    @Test
    fun `misused rules are compile errors`() {
        Harness.assertCompileError("@Check fun top() = true", "a top-level or local function has no object to check")
        Harness.assertCompileError("class A(val a: Int) { @Check fun r(x: Int) = x > a }", "a rule takes no parameters")
        Harness.assertCompileError("class A(val a: Int) { @Check fun r() = a }", "a rule returns Boolean")
    }
}
