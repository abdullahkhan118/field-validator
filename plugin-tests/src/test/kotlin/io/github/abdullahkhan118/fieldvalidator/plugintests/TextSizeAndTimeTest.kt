package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TextSizeAndTimeTest {

    @Test
    fun `NotBlank rejects empty and whitespace-only strings`() {
        val result = Harness.compileOk(
            """
            class C(@NotBlank val s: String)
            fun ok() = C(" a ")
            fun empty() = C("")
            fun blank() = C("   ")
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("C.s: must not be blank", result.assertViolation("empty").message)
        result.assertViolation("blank")
    }

    @Test
    fun `Email accepts addresses and rejects junk without leaking the value`() {
        val result = Harness.compileOk(
            """
            class C(@Email val e: String)
            fun ok() = C("ada.lovelace+tag@example.co.uk")
            fun noAt() = C("SECRET-not-an-email")
            fun noDot() = C("a@b")
            fun spaces() = C("a b@example.com")
            """.trimIndent(),
        )
        result.assertValid("ok")
        val e = result.assertViolation("noAt")
        assertEquals("C.e: must be a valid email address", e.message)
        result.assertViolation("noDot"); result.assertViolation("spaces")
    }

    @Test
    fun `Pattern ignoreCase`() {
        val result = Harness.compileOk(
            """
            class Sensitive(@Pattern("[a-z]+") val s: String)
            class Insensitive(@Pattern("[a-z]+", ignoreCase = true) val s: String)
            fun a() = Sensitive("ABC")
            fun b() = Insensitive("ABC")
            """.trimIndent(),
        )
        result.assertViolation("a")
        result.assertValid("b")
    }

    @Test
    fun `Size on strings, lists, sets, maps and arrays`() {
        val result = Harness.compileOk(
            """
            class C(
                @Size(min = 2, max = 3) val s: String,
                @Size(min = 1, max = 2) val list: List<Int>,
                @Size(max = 2) val set: Set<String>,
                @Size(min = 1) val map: Map<String, Int>,
                @Size(min = 2, max = 2) val ints: IntArray,
                @Size(max = 1) val objs: Array<String>,
            )
            fun ok() = C("ab", listOf(1), setOf("a"), mapOf("a" to 1), intArrayOf(1, 2), arrayOf("x"))
            fun shortString() = C("a", listOf(1), setOf("a"), mapOf("a" to 1), intArrayOf(1, 2), arrayOf("x"))
            fun noItems() = C("ab", emptyList(), setOf("a"), mapOf("a" to 1), intArrayOf(1, 2), arrayOf("x"))
            fun bigSet() = C("ab", listOf(1), setOf("a", "b", "c"), mapOf("a" to 1), intArrayOf(1, 2), arrayOf("x"))
            fun noEntries() = C("ab", listOf(1), setOf("a"), emptyMap(), intArrayOf(1, 2), arrayOf("x"))
            fun wrongIntArray() = C("ab", listOf(1), setOf("a"), mapOf("a" to 1), intArrayOf(1), arrayOf("x"))
            fun bigArray() = C("ab", listOf(1), setOf("a"), mapOf("a" to 1), intArrayOf(1, 2), arrayOf("x", "y"))
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("C.s: length must be in 2..3", result.assertViolation("shortString").message)
        assertEquals("C.list: size must be in 1..2", result.assertViolation("noItems").message)
        assertEquals("C.set: size must be at most 2", result.assertViolation("bigSet").message)
        assertEquals("C.map: size must be at least 1", result.assertViolation("noEntries").message)
        assertEquals("C.ints: size must be exactly 2", result.assertViolation("wrongIntArray").message)
        assertEquals("C.objs: size must be at most 1", result.assertViolation("bigArray").message)
    }

    @Test
    fun `FixedSize and NotEmpty`() {
        val result = Harness.compileOk(
            """
            class C(@FixedSize(3) val code: String, @NotEmpty val tags: List<String>)
            fun ok() = C("abc", listOf("x"))
            fun wrongLength() = C("ab", listOf("x"))
            fun noTags() = C("abc", emptyList())
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("C.code: length must be exactly 3", result.assertViolation("wrongLength").message)
        assertEquals("C.tags: must not be empty", result.assertViolation("noTags").message)
    }

    @Test
    fun `a list of self-validating objects needs no cascade and its own size rules apply`() {
        val result = Harness.compileOk(
            """
            class User(@Range(min = 18) val age: Int)
            class Users(@Size(min = 1, max = 2) val users: List<User>)
            fun ok() = Users(listOf(User(20)))
            fun badUser() = Users(listOf(User(7)))
            fun empty() = Users(emptyList())
            fun tooMany() = Users(listOf(User(20), User(21), User(22)))
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("User", result.assertViolation("badUser").result.errors.single().className)
        assertEquals("Users", result.assertViolation("empty").result.errors.single().className)
        result.assertViolation("tooMany")
    }

    @Test
    fun `AssertTrue and AssertFalse`() {
        val result = Harness.compileOk(
            """
            class C(@AssertTrue val accepted: Boolean, @AssertFalse val banned: Boolean?)
            fun ok() = C(true, false)
            fun okNull() = C(true, null)
            fun notAccepted() = C(false, false)
            fun banned() = C(true, true)
            """.trimIndent(),
        )
        result.assertValid("ok"); result.assertValid("okNull")
        assertEquals("C.accepted: must be true", result.assertViolation("notAccepted").message)
        assertEquals("C.banned: must be false", result.assertViolation("banned").message)
    }

    @Test
    fun `Past and Future use the configurable clock`() {
        val result = Harness.compileOk(
            """
            import java.time.*
            import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationClock

            class Event(
                @Past val created: LocalDate,
                @FutureOrPresent val starts: LocalDateTime,
                @PastOrPresent val seen: Instant,
                @Future val ends: ZonedDateTime,
                @Past val offset: OffsetDateTime?,
                @Past val legacy: java.util.Date,
            )
            fun fixClock() { ValidationClock.clock = Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC) }
            private val zone = ZoneOffset.UTC
            fun ok() = Event(
                LocalDate.of(2026, 6, 14), LocalDateTime.of(2026, 6, 15, 12, 0), Instant.parse("2026-06-15T12:00:00Z"),
                ZonedDateTime.of(2026, 6, 16, 0, 0, 0, 0, zone), null, java.util.Date.from(Instant.parse("2026-01-01T00:00:00Z")),
            )
            fun badPast() = Event(
                LocalDate.of(2026, 6, 15), LocalDateTime.of(2026, 6, 15, 12, 0), Instant.parse("2026-06-15T12:00:00Z"),
                ZonedDateTime.of(2026, 6, 16, 0, 0, 0, 0, zone), null, java.util.Date.from(Instant.parse("2026-01-01T00:00:00Z")),
            )
            fun badFuture() = Event(
                LocalDate.of(2026, 6, 14), LocalDateTime.of(2026, 6, 15, 11, 59), Instant.parse("2026-06-15T12:00:00Z"),
                ZonedDateTime.of(2026, 6, 16, 0, 0, 0, 0, zone), null, java.util.Date.from(Instant.parse("2026-01-01T00:00:00Z")),
            )
            fun badSeen() = Event(
                LocalDate.of(2026, 6, 14), LocalDateTime.of(2026, 6, 15, 12, 0), Instant.parse("2026-06-15T12:00:01Z"),
                ZonedDateTime.of(2026, 6, 16, 0, 0, 0, 0, zone), null, java.util.Date.from(Instant.parse("2026-01-01T00:00:00Z")),
            )
            fun badLegacy() = Event(
                LocalDate.of(2026, 6, 14), LocalDateTime.of(2026, 6, 15, 12, 0), Instant.parse("2026-06-15T12:00:00Z"),
                ZonedDateTime.of(2026, 6, 16, 0, 0, 0, 0, zone), null, java.util.Date.from(Instant.parse("2027-01-01T00:00:00Z")),
            )
            """.trimIndent(),
        )
        result.call("fixClock")
        result.assertValid("ok")
        assertEquals("Event.created: must be in the past", result.assertViolation("badPast").message)
        assertEquals("Event.starts: must be in the future or present", result.assertViolation("badFuture").message)
        assertEquals("Event.seen: must be in the past or present", result.assertViolation("badSeen").message)
        assertEquals("Event.legacy: must be in the past", result.assertViolation("badLegacy").message)
    }
}
