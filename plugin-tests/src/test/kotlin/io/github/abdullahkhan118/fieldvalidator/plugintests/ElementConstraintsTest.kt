package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Constraints on the elements of collections, arrays and maps: `List<@Email String>`. */
class ElementConstraintsTest {

    @Test
    fun `every element of a list is checked and named by position`() {
        val result = Harness.compileOk(
            """
            class Team(@Size(max = 3) val emails: List<@Email String>)
            fun ok() = Team(listOf("a@b.co", "c@d.co"))
            fun bad() = Team(listOf("a@b.co", "nope"))
            fun tooMany() = Team(listOf("a@b.co", "a@b.co", "a@b.co", "a@b.co"))
            fun empty() = Team(emptyList())
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertValid("empty")
        assertEquals("Team.emails[1]: must be a valid email address", result.assertViolation("bad").message)
        assertEquals("Team.emails: size must be at most 3", result.assertViolation("tooMany").message)
    }

    @Test
    fun `sets, arrays, nullable containers and nullable elements`() {
        val result = Harness.compileOk(
            """
            class C(val tags: Set<@Size(min = 2) String>, val scores: Array<@Range(min = 0, max = 10) Int>, val maybe: List<@Positive Int?>?)
            fun ok() = C(setOf("ab"), arrayOf(0, 10), listOf(1, null))
            fun nullList() = C(setOf("ab"), arrayOf(), null)
            fun badSet() = C(setOf("ab", "x"), arrayOf(), null)
            fun badArray() = C(setOf("ab"), arrayOf(5, 11), null)
            fun badNullable() = C(setOf("ab"), arrayOf(), listOf(null, 0))
            """.trimIndent(),
        )
        result.assertValid("ok")
        result.assertValid("nullList")
        assertEquals("C.tags[1]: length must be at least 2", result.assertViolation("badSet").message)
        assertEquals("C.scores[1]: must be in 0..10", result.assertViolation("badArray").message)
        assertEquals("C.maybe[1]: must be positive", result.assertViolation("badNullable").message)
    }

    @Test
    fun `map keys and values`() {
        val result = Harness.compileOk(
            """
            class Scores(val byName: Map<@NotBlank String, @Range(min = 0, max = 100) Int>)
            fun ok() = Scores(mapOf("ada" to 90))
            fun badKey() = Scores(mapOf("ada" to 1, " " to 2))
            fun badValue() = Scores(mapOf("ada" to 101))
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("Scores.byName.keys[1]: must not be blank", result.assertViolation("badKey").message)
        assertEquals("Scores.byName.values[0]: must be in 0..100", result.assertViolation("badValue").message)
    }

    @Test
    fun `function parameters, setters and body properties`() {
        val result = Harness.compileOk(
            """
            fun send(to: List<@Email String>) = to.size
            class Inbox { var addresses: List<@Email String> = emptyList() }
            fun badCall() = send(listOf("x"))
            fun badSet() { Inbox().addresses = listOf("a@b.co", "x") }
            fun okSet() { Inbox().addresses = listOf("a@b.co") }
            """.trimIndent(),
        )
        assertEquals("send.to[0]: must be a valid email address", result.assertViolation("badCall").message)
        assertEquals("Inbox.addresses[1]: must be a valid email address", result.assertViolation("badSet").message)
        result.assertValid("okSet")
    }

    @Test
    fun `element types are checked at compile time`() {
        Harness.assertCompileError("class A(val l: List<@Email Int>)", "@Email applies to String or CharSequence")
        Harness.assertCompileError("class A(val l: @Email String)", "put a constraint on the whole value on the declaration")
        Harness.assertCompileError("class A(val l: List<List<@Email String>>)", "only one level is supported")
        Harness.assertCompileError("class Box<T>(val t: T)\nclass A(val b: Box<@Email String>)", "this type is not a Collection, Iterable, Array or Map")
    }
}
