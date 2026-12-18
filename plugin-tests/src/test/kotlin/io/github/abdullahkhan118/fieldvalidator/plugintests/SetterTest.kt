package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

/** A constrained `var` can never be assigned an invalid value, and keeps its old value when it fails. */
class SetterTest {

    @Test
    fun `assigning an invalid value throws and leaves the old value`() {
        val result = Harness.compileOk(
            """
            class Account(@Range(min = 0, max = 1000) var balance: Int, @NotBlank var owner: String)
            fun ok(): Int { val a = Account(10, "Ada"); a.balance = 500; a.owner = "Bob"; return a.balance }
            fun badBalance(): Int { val a = Account(10, "Ada"); a.balance = 5000; return a.balance }
            fun badOwner() { Account(10, "Ada").owner = " " }
            fun unchanged(): Int {
                val a = Account(10, "Ada")
                try { a.balance = -1 } catch (e: IllegalArgumentException) { }
                return a.balance
            }
            """.trimIndent(),
        )
        assertEquals(500, result.call("ok"))
        assertEquals("Account.balance: must be in 0..1000", result.assertViolation("badBalance").message)
        assertEquals("Account.owner: must not be blank", result.assertViolation("badOwner").message)
        assertEquals(10, result.call("unchanged"), "a rejected assignment must not change the value")
    }

    @Test
    fun `assignments inside the class are checked too`() {
        val result = Harness.compileOk(
            """
            class Counter(@Range(min = 0, max = 3) var count: Int) {
                fun bump() { count = count + 1 }
            }
            fun ok() = Counter(2).also { it.bump() }.count
            fun bad() = Counter(3).bump()
            """.trimIndent(),
        )
        assertEquals(3, result.call("ok"))
        result.assertViolation("bad")
    }

    @Test
    fun `compound assignment and nullable vars`() {
        val result = Harness.compileOk(
            """
            class Box(@Range(min = 0, max = 10) var n: Int, @Size(max = 2) var tags: List<String>?)
            fun plusAssign(): Int { val b = Box(9, null); b.n += 1; return b.n }
            fun overflow() { val b = Box(10, null); b.n += 1 }
            fun nullOk() { val b = Box(1, listOf("a")); b.tags = null }
            fun tooMany() { Box(1, null).tags = listOf("a", "b", "c") }
            """.trimIndent(),
        )
        assertEquals(10, result.call("plusAssign"))
        result.assertViolation("overflow")
        result.assertValid("nullOk")
        result.assertViolation("tooMany")
    }

    @Test
    fun `val properties have no setter and data class copy still works`() {
        val result = Harness.compileOk(
            """
            data class P(@Range(min = 0, max = 10) var n: Int)
            fun copyOk() = P(1).copy(n = 5).n
            fun copyBad() = P(1).copy(n = 50)
            fun setBad() { val p = P(1); p.n = 50 }
            """.trimIndent(),
        )
        assertEquals(5, result.call("copyOk"))
        result.assertViolation("copyBad")
        result.assertViolation("setBad")
    }

    @Test
    fun `a private var is checked on assignment inside the class too`() {
        val result = Harness.compileOk(
            """
            class Hidden(@Range(min = 0, max = 10) private var n: Int) {
                fun set(v: Int) { n = v }
                fun get() = n
            }
            fun badConstruction() = Hidden(99)
            fun setInside(): Int { val h = Hidden(1); h.set(99); return h.get() }
            fun setOk(): Int { val h = Hidden(1); h.set(7); return h.get() }
            """.trimIndent(),
        )
        result.assertViolation("badConstruction")
        result.assertViolation("setInside")
        assertEquals(7, result.call("setOk"))
    }

    @ParameterizedTest
    @EnumSource(value = PluginOrder::class, names = ["SERIALIZATION_FIRST", "OURS_FIRST"])
    fun `serialization decoding and setters work together`(order: PluginOrder) {
        val result = Harness.compileOk(
            """
            import kotlinx.serialization.Serializable
            import kotlinx.serialization.json.Json
            @Serializable class S(@Range(min = 1, max = 10) var a: Int)
            fun decodeOk() = Json.decodeFromString<S>("{\"a\":5}").a
            fun decodeBad() = Json.decodeFromString<S>("{\"a\":99}")
            fun setBad() { Json.decodeFromString<S>("{\"a\":5}").a = 99 }
            """.trimIndent(),
            order,
        )
        assertEquals(5, result.call("decodeOk"))
        result.assertViolation("decodeBad")
        result.assertViolation("setBad")
    }
}
