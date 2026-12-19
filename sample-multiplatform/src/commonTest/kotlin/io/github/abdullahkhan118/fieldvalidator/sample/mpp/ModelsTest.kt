package io.github.abdullahkhan118.fieldvalidator.sample.mpp

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@Suppress("CONSTANT_VIOLATES_CONSTRAINT")
class ModelsTest {
    @Test
    fun constructorAndElementChecks() {
        assertEquals("Ada", Member("Ada", 36, listOf("ada@example.com")).name)
        assertEquals("Member.age: must be at least 18", assertFailsWith<ValidationException> { Member("Ada", 5) }.message)
        assertEquals("Member.emails[0]: must be a valid email address", assertFailsWith<ValidationException> { Member("Ada", 36, listOf("x")) }.message)
        assertEquals("Member.name: must not be blank", assertFailsWith<ValidationException> { Member(" ", 36) }.message)
    }

    @Test
    fun rulesAndSetters() {
        val booking = Booking(1, 5)
        assertFailsWith<ValidationException> { booking.end = 0 }
        assertEquals(5, booking.end)
        assertFailsWith<ValidationException> { Booking(3, 2) }
    }

    @Test
    fun valueClassesAndFunctions() {
        assertEquals("ABC", Code("ABC").value)
        assertEquals("Code.value: does not match pattern '[A-Z]{3}'", assertFailsWith<ValidationException> { Code("abc") }.message)
        assertEquals("greet.name: must not be blank", assertFailsWith<ValidationException> { greet("") }.message)
    }
}
