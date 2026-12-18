package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.KotlinCompilation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Proves the generated validation function is called automatically: no test below ever calls a validate
 * function. The user code only constructs objects, copies them, assigns to properties and calls functions.
 */
class AutomaticValidationTest {

    @Test
    fun `a violation's stack trace shows the constructor calling the generated validate method`() {
        val result = Harness.compileOk(
            """
            class User(@Range(min = 18) val age: Int)
            fun make(age: Int) = User(age)
            """.trimIndent(),
        )
        val frames = result.assertViolation("make", 7).stackTrace.map { "${it.className}.${it.methodName}" }

        val check = frames.indexOfFirst { it.endsWith("ChecksKt.checkRange") }
        val validate = frames.indexOf("User.\$validateConstructorProperties")
        val constructor = frames.indexOf("User.<init>")
        assertTrue(check >= 0 && validate >= 0 && constructor >= 0, "expected check, validate and constructor frames in $frames")
        // Innermost first: the runtime check, called by the generated private method, called by the constructor.
        assertTrue(check < validate && validate < constructor, "wrong call order in $frames")
        assertEquals(validate + 1, constructor, "the constructor must call the validate method directly: $frames")
    }

    private val countingClock = """
        import java.time.*
        import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationClock

        var clockReads = 0
        /** Every date/time check reads the clock exactly once, so the counter counts executed validations. */
        class CountingClock : Clock() {
            override fun getZone(): ZoneId = ZoneOffset.UTC
            override fun withZone(zone: ZoneId): Clock = this
            override fun instant(): Instant { clockReads++; return Instant.parse("2026-06-15T12:00:00Z") }
        }
        fun reset() { clockReads = 0; ValidationClock.clock = CountingClock() }
        fun reads() = clockReads
        private val past = LocalDate.of(2020, 1, 1)
    """.trimIndent()

    @Test
    fun `a valid object is validated exactly once per construction without any explicit call`() {
        val result = Harness.compileOk(
            """
            $countingClock
            class Event(@Past val on: LocalDate, val title: String)
            fun create() = Event(past, "launch")
            """.trimIndent(),
        )
        result.call("reset")
        assertEquals(0, result.call("reads"))
        result.assertValid("create")
        assertEquals(1, result.call("reads"), "constructing one object must run the validation once")
        result.assertValid("create")
        assertEquals(2, result.call("reads"))
    }

    @Test
    fun `copy, setters, secondary constructors and function calls all trigger validation by themselves`() {
        val result = Harness.compileOk(
            """
            $countingClock
            data class Dated(@Past var on: LocalDate)
            class Holder {
                @Past var created: LocalDate = past
                constructor()
                constructor(x: Int) { created = past }
            }
            fun check(@Past day: LocalDate) = day
            fun construct() = Dated(past)
            fun copying() = Dated(past).copy(on = LocalDate.of(2021, 1, 1))
            fun assigning() { val d = Dated(past); d.on = LocalDate.of(2019, 1, 1) }
            fun bodyProperty() = Holder()
            fun viaSecondary() = Holder(1)
            fun callFunction() = check(past)
            """.trimIndent(),
        )
        fun readsAfter(action: String): Any? {
            result.call("reset")
            result.call(action)
            return result.call("reads")
        }
        assertEquals(1, readsAfter("construct"), "constructor")
        assertEquals(2, readsAfter("copying"), "constructor + copy() constructor")
        assertEquals(2, readsAfter("assigning"), "constructor + setter")
        assertEquals(1, readsAfter("bodyProperty"), "body property initial value")
        assertEquals(2, readsAfter("viaSecondary"), "body property initial value + assignment in the secondary constructor")
        assertEquals(1, readsAfter("callFunction"), "function entry")
    }

    @Test
    fun `the generated validate method is private so only the object itself can call it`() {
        val source = """
            class A(@Range(min = 1) val n: Int)
            fun peek(a: A) = a.`${'$'}validateConstructorProperties`()
        """.trimIndent()
        val result = Harness.compile(source)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, result.messages)
        assertTrue(
            result.messages.contains("validateConstructorProperties") && result.messages.contains("private"),
            "calling the generated method from outside must be rejected as private:\n${result.messages}",
        )
    }
}
