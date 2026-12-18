package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConstructionPathsTest {

    @Test
    fun `valid values create an instance`() {
        val result = Harness.compileOk(
            """
            class User(@Pattern("[A-Za-z ]{2,32}") val name: String, @IntRange(min = 18, max = 150) val age: Int)
            fun ok() = User("Ada Lovelace", 36)
            """.trimIndent(),
        )
        result.assertValid("ok")
    }

    @Test
    fun `private val is checked`() {
        val result = Harness.compileOk(
            """
            class Secret(@IntRange(min = 1, max = 5) private val level: Int) { fun level() = level }
            fun ok() = Secret(3)
            fun bad() = Secret(6)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("level", result.assertViolation("bad").result.errors.single().field)
    }

    @Test
    fun `plain constructor parameter is checked before any field is assigned`() {
        val result = Harness.compileOk(
            """
            var sideEffect = 0
            class Plain(@IntRange(min = 1, max = 5) amount: Int) { val doubled = amount * 2.also { sideEffect++ } }
            fun ok() = Plain(3)
            fun bad() = Plain(0)
            fun sideEffects() = sideEffect
            """.trimIndent(),
        )
        result.assertValid("ok")
        val before = result.call("sideEffects") as Int
        result.assertViolation("bad")
        assertEquals(before, result.call("sideEffects"), "the initializer must not run for an invalid instance")
    }

    @Test
    fun `copy of a data class with an invalid value throws`() {
        val result = Harness.compileOk(
            """
            data class Person(@IntRange(min = 0, max = 150) val age: Int, val name: String)
            fun ok() = Person(10, "a").copy(age = 20)
            fun bad() = Person(10, "a").copy(age = 200)
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertViolation("bad")
    }

    @Test
    fun `secondary constructors delegate to the checked primary constructor`() {
        val result = Harness.compileOk(
            """
            class Temp(@IntRange(min = -50, max = 60) val celsius: Int) {
                constructor(fahrenheit: Double) : this(((fahrenheit - 32) * 5 / 9).toInt())
            }
            fun ok() = Temp(100.0)
            fun bad() = Temp(1000.0)
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertViolation("bad")
    }

    @Test
    fun `nested inner and generic classes are checked`() {
        val result = Harness.compileOk(
            """
            class Outer(val tag: String) {
                class Nested(@IntRange(min = 1, max = 3) val n: Int)
                inner class Inner(@IntRange(min = 1, max = 3) val n: Int)
                fun inner(n: Int) = Inner(n)
            }
            class Box<T>(val item: T, @IntRange(min = 1, max = 3) val count: Int)
            fun nestedOk() = Outer.Nested(2)
            fun nestedBad() = Outer.Nested(9)
            fun innerOk() = Outer("x").inner(2)
            fun innerBad() = Outer("x").inner(9)
            fun genericOk() = Box("a", 2)
            fun genericBad() = Box("a", 9)
            fun localBad(): Any { class Local(@IntRange(min = 1, max = 3) val n: Int); return Local(9) }
            """.trimIndent(),
        )
        listOf("nestedOk", "innerOk", "genericOk").forEach { result.assertValid(it) }
        assertEquals("Outer.Nested", result.assertViolation("nestedBad").result.errors.single().className)
        assertEquals("Outer.Inner", result.assertViolation("innerBad").result.errors.single().className)
        assertEquals("Box", result.assertViolation("genericBad").result.errors.single().className)
        result.assertViolation("localBad")
    }

    @Test
    fun `null passes every constraint`() {
        val result = Harness.compileOk(
            """
            class Opt(
                @IntRange(min = 1, max = 3) val a: Int?,
                @Pattern("[a-z]+") val b: String?,
                @Distinct(["x", "y"]) val c: String?,
                @LongDistinct([1L]) val d: Long?,
            )
            fun allNull() = Opt(null, null, null, null)
            fun badNonNull() = Opt(9, null, null, null)
            """.trimIndent(),
        )
        result.assertValid("allNull")
        result.assertViolation("badNonNull")
    }

    @Test
    fun `annotations on the parameter, property and field all work`() {
        val result = Harness.compileOk(
            """
            class Placements(
                @IntRange(min = 1, max = 3) val onParam: Int,
                @property:IntRange(min = 1, max = 3) val onProperty: Int,
                @field:IntRange(min = 1, max = 3) val onField: Int,
            )
            fun ok() = Placements(1, 2, 3)
            fun badParam() = Placements(9, 2, 3)
            fun badProperty() = Placements(1, 9, 3)
            fun badField() = Placements(1, 2, 9)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("onParam", result.assertViolation("badParam").result.errors.single().field)
        assertEquals("onProperty", result.assertViolation("badProperty").result.errors.single().field)
        assertEquals("onField", result.assertViolation("badField").result.errors.single().field)
    }

    @Test
    fun `constraints are checked in declaration order and only the first violation is reported`() {
        val result = Harness.compileOk(
            """
            class Two(@IntRange(min = 1, max = 3) val first: Int, @IntRange(min = 1, max = 3) val second: Int)
            fun bothBad() = Two(9, 9)
            """.trimIndent(),
        )
        assertEquals("first", result.assertViolation("bothBad").result.errors.single().field)
    }

    @Test
    fun `superclass is checked before the subclass`() {
        val result = Harness.compileOk(
            """
            open class Base(@IntRange(min = 1, max = 3) val a: Int)
            class Derived(a: Int, @IntRange(min = 1, max = 3) val b: Int) : Base(a)
            fun bothBad() = Derived(9, 9)
            fun subBad() = Derived(1, 9)
            fun ok() = Derived(1, 1)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("Base", result.assertViolation("bothBad").result.errors.single().className)
        assertEquals("Derived", result.assertViolation("subBad").result.errors.single().className)
    }

    @Test
    fun `value classes are checked`() {
        val result = Harness.compileOk(
            """
            @JvmInline value class Percent(@IntRange(min = 0, max = 100) val value: Int)
            fun ok() = Percent(50).value
            fun bad() = Percent(500).value
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertViolation("bad")
    }

    @Test
    fun `error message names class property and constraint but never the value`() {
        val result = Harness.compileOk(
            """
            class Account(
                @Pattern("[a-z]+@[a-z]+\\.com") val email: String,
                @IntRange(min = 18, max = 150) val age: Int,
                @Distinct(["ADMIN", "USER"]) val role: String,
            )
            fun badEmail() = Account("SECRET-VALUE-123", 30, "USER")
            fun badAge() = Account("a@b.com", 424242, "USER")
            fun badRole() = Account("a@b.com", 30, "ROOT-SECRET")
            """.trimIndent(),
        )
        val email = result.assertViolation("badEmail")
        assertEquals("Account.email: does not match pattern '[a-z]+@[a-z]+\\.com'", email.message)
        assertFalse(email.message!!.contains("SECRET"))
        val age = result.assertViolation("badAge")
        assertEquals("Account.age: must be in 18..150", age.message)
        assertFalse(age.message!!.contains("424242"))
        val role = result.assertViolation("badRole")
        assertEquals("Account.role: must be one of [ADMIN, USER]", role.message)
        assertFalse(role.message!!.contains("ROOT"))
    }

    @Test
    fun `a custom message replaces the default text`() {
        val result = Harness.compileOk(
            """
            class Custom(@IntRange(min = 1, max = 3, message = "pick one to three") val n: Int)
            fun bad() = Custom(9)
            """.trimIndent(),
        )
        assertEquals("Custom.n: pick one to three", result.assertViolation("bad").message)
    }

    @Test
    fun `a class without constraints is left alone`() {
        val source = """
            class Plain(val a: Int, val b: String) { init { println(a) } }
            data class Data(val x: Double)
        """.trimIndent()
        val with = Harness.compile(source, withPlugin = true)
        val without = Harness.compile(source, withPlugin = false)
        fun bytes(r: com.tschuchort.compiletesting.JvmCompilationResult) =
            r.generatedFiles.filter { it.extension == "class" }.sortedBy { it.name }.associate { it.name to it.readBytes().toList() }
        assertTrue(bytes(with).isNotEmpty())
        assertEquals(bytes(without), bytes(with))
    }
}
