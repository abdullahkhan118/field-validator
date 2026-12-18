package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Constraints on function parameters are checked on entry, before any of the body runs. */
class FunctionParametersTest {

    @Test
    fun `top-level function checks its arguments on entry`() {
        val result = Harness.compileOk(
            """
            var ran = 0
            fun register(@Range(min = 18) age: Int, @NotBlank name: String): String { ran++; return name }
            fun ok() = register(30, "Ada")
            fun badAge() = register(7, "Ada")
            fun badName() = register(30, " ")
            fun ranCount() = ran
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("register.age: must be at least 18", result.assertViolation("badAge").message)
        assertEquals("register.name: must not be blank", result.assertViolation("badName").message)
        assertEquals(1, result.call("ranCount"), "the body must not run for invalid arguments")
    }

    @Test
    fun `member, expression-bodied, extension and generic functions`() {
        val result = Harness.compileOk(
            """
            class Greeter {
                fun greet(@Pattern("[A-Za-z]+") name: String) = "Hello " + name
                fun <T> firstOf(@NotEmpty items: List<T>): T = items.first()
            }
            fun String.repeatTimes(@Range(min = 1, max = 3) times: Int): String = repeat(times)
            fun ok() = Greeter().greet("Ada") + Greeter().firstOf(listOf(1)) + "x".repeatTimes(2)
            fun badGreet() = Greeter().greet("Ada1")
            fun badList() = Greeter().firstOf(emptyList<Int>())
            fun badTimes() = "x".repeatTimes(4)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("Greeter.greet.name: does not match pattern '[A-Za-z]+'", result.assertViolation("badGreet").message)
        assertEquals("Greeter.firstOf.items: must not be empty", result.assertViolation("badList").message)
        assertEquals("repeatTimes.times: must be in 1..3", result.assertViolation("badTimes").message)
    }

    @Test
    fun `local functions and nested classes`() {
        val result = Harness.compileOk(
            """
            class Outer { class Inner { fun go(@Positive n: Int) = n } }
            fun ok(): Int {
                fun local(@Range(max = 5) n: Int) = n
                return local(5)
            }
            fun bad(): Int {
                fun local(@Range(max = 5) n: Int) = n
                return local(6)
            }
            fun badInner() = Outer.Inner().go(0)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("local.n: must be at most 5", result.assertViolation("bad").message)
        assertEquals("Outer.Inner.go.n: must be positive", result.assertViolation("badInner").message)
    }

    @Test
    fun `default argument values are checked after defaults are applied`() {
        val result = Harness.compileOk(
            """
            fun f(@Range(min = 1, max = 10) n: Int = 50) = n
            fun ok() = f(5)
            fun badDefault() = f()
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertViolation("badDefault")
    }

    @Test
    fun `secondary constructor parameters are checked`() {
        val result = Harness.compileOk(
            """
            class Temp(val celsius: Int) {
                constructor(@Range(min = 0, max = 400) kelvinTenths: Long) : this((kelvinTenths / 10).toInt())
            }
            fun ok() = Temp(100L)
            fun bad() = Temp(9999L)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("Temp.kelvinTenths: must be in 0..400", result.assertViolation("bad").message)
    }

    @Test
    fun `overriding functions and interface default methods are checked where they have a body`() {
        val result = Harness.compileOk(
            """
            interface Shape { fun scale(@Positive factor: Double): Double = factor }
            open class Base { open fun size(@Range(min = 1) n: Int) = n }
            class Derived : Base() { override fun size(@Range(min = 1, max = 5) n: Int) = n * 2 }
            fun okDefault() = object : Shape {}.scale(2.0)
            fun badDefault() = object : Shape {}.scale(-1.0)
            fun okOverride() = Derived().size(5)
            fun badOverride() = Derived().size(6)
            """.trimIndent(),
        )
        result.assertValid("okDefault"); result.assertValid("okOverride")
        result.assertViolation("badDefault")
        assertEquals("Derived.size.n: must be in 1..5", result.assertViolation("badOverride").message)
    }

    @Test
    fun `inline functions, nullable parameters and varied types`() {
        val result = Harness.compileOk(
            """
            inline fun twice(@Positive n: Int, block: (Int) -> Int) = block(block(n))
            fun maybe(@Range(min = 1) n: Int?) = n
            fun email(@Email e: String, @AssertTrue ok: Boolean) = e
            fun ok() = twice(2) { it + 1 }
            fun nullOk() = maybe(null)
            fun badInline() = twice(0) { it }
            fun badMaybe() = maybe(0)
            fun badEmail() = email("nope", true)
            fun badFlag() = email("a@b.co", false)
            """.trimIndent(),
        )
        result.assertValid("ok"); result.assertValid("nullOk")
        result.assertViolation("badInline"); result.assertViolation("badMaybe")
        result.assertViolation("badEmail"); result.assertViolation("badFlag")
    }

    @Test
    fun `copy of a data class and constructors are not checked twice`() {
        val result = Harness.compileOk(
            """
            data class P(@Range(min = 0, max = 10) val n: Int)
            fun bad() = P(1).copy(n = 99)
            """.trimIndent(),
        )
        assertEquals("P.n: must be in 0..10", result.assertViolation("bad").message)
    }
}
