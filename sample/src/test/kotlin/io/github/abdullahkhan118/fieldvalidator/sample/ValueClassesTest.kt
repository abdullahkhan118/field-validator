package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Reusable validated types built from value classes, end to end through the real Gradle plugin. */
class ValueClassesTest {

    private fun rejected(block: () -> Any?): String = assertThrows(ValidationException::class.java) { block() }.message!!

    private val ada = Customer(Username("ada_l"), EmailAddress("ada@example.com"), Age(36), CountryCode("GB"))

    @Test
    fun `each value class accepts valid values and rejects invalid ones`() {
        assertEquals("ada@example.com", EmailAddress("ada@example.com").value)
        assertEquals("EmailAddress.value: must be a valid email address", rejected { EmailAddress("not an email") })

        assertEquals("ada_l", Username("ada_l").value)
        assertEquals("Username.value: length must be in 3..16", rejected { Username("ab") })
        assertEquals("Username.value: does not match pattern '[a-z0-9_]+'", rejected { Username("Ada!") })

        assertEquals(36, Age(36).years)
        assertEquals("Age.years: must be in 0..150", rejected { Age(-1) })

        assertEquals(12.5, Percent(12.5).value)
        assertEquals("Percent.value: must be in [0.0, 100.0]", rejected { Percent(101.0) })

        assertEquals(3, Quantity(3).value)
        assertEquals("Quantity.value: must be positive", rejected { Quantity(0) })

        assertEquals(0.01, Price(0.01).amount)
        assertEquals("Price.amount: must be greater than 0.0", rejected { Price(0.0) })

        assertEquals("GB", CountryCode("GB").code)
        assertEquals("CountryCode.code: does not match pattern '[A-Z]{2}'", rejected { CountryCode("gbr") })
    }

    @Test
    fun `several constraints on one value run in declaration order`() {
        // "A" breaks both rules: the size check is declared first, so it is the one reported.
        assertEquals("Username.value: length must be in 3..16", rejected { Username("A") })
    }

    @Test
    fun `the same rule is reused everywhere the type appears`() {
        val email = EmailAddress("ada@example.com")
        val newsletter = Newsletter()
        assertTrue(newsletter.subscribe(email))
        assertFalse(newsletter.subscribe(EmailAddress("ada@example.com")), "value classes compare by value")
        assertEquals(1, newsletter.size)
        assertEquals(email, ada.email)
        // There is no way to build an invalid address to pass to either place.
        rejected { newsletter.subscribe(EmailAddress("broken")) }
        rejected { ada.copy(email = EmailAddress("broken")) }
    }

    @Test
    fun `functions taking validated types need no checks of their own`() {
        assertEquals("Welcome ada_l! A mail is on its way to ada@example.com.", sendWelcome(ada.email, ada.username))
    }

    @Test
    fun `optional value class properties accept null`() {
        assertNull(ada.backupEmail)
        assertEquals("ada@work.example", ada.copy(backupEmail = EmailAddress("ada@work.example")).backupEmail!!.value)
    }

    @Test
    fun `value classes compose with ordinary constraints`() {
        val line = OrderLine("book", Quantity(2), Price(12.5))
        assertEquals(25.0, line.total)
        assertEquals(22.5, Order(ada, listOf(line), Percent(10.0)).total)
        assertEquals("Order.lines: must not be empty", rejected { Order(ada, emptyList()) })
    }

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `JSON decoding goes through the value classes, so invalid input is rejected`() {
        val customer = json.decodeFromString<Customer>("""{"username":"ada_l","email":"ada@example.com","age":36,"country":"GB"}""")
        assertEquals(ada, customer)
        assertEquals(
            "EmailAddress.value: must be a valid email address",
            rejected { json.decodeFromString<Customer>("""{"username":"ada_l","email":"nope","age":36,"country":"GB"}""") },
        )
        assertEquals(
            "Age.years: must be in 0..150",
            rejected { json.decodeFromString<Customer>("""{"username":"ada_l","email":"ada@example.com","age":999,"country":"GB"}""") },
        )
    }

    @Test
    fun `nested JSON is validated at every level`() {
        val customer = """{"username":"ada_l","email":"ada@example.com","age":36,"country":"GB"}"""
        val valid = json.decodeFromString<Order>(
            """{"customer":$customer,"lines":[{"sku":"book","quantity":2,"unitPrice":12.5}],"discount":10.0}""",
        )
        assertEquals(22.5, valid.total)
        assertEquals(
            "Quantity.value: must be positive",
            rejected { json.decodeFromString<Order>("""{"customer":$customer,"lines":[{"sku":"book","quantity":0,"unitPrice":12.5}]}""") },
        )
        assertEquals(
            "Order.lines: must not be empty",
            rejected { json.decodeFromString<Order>("""{"customer":$customer,"lines":[]}""") },
        )
        assertEquals(
            "Percent.value: must be in [0.0, 100.0]",
            rejected {
                json.decodeFromString<Order>(
                    """{"customer":$customer,"lines":[{"sku":"book","quantity":1,"unitPrice":1.0}],"discount":150.0}""",
                )
            },
        )
    }

    @Test
    fun `encoding a validated object round-trips`() {
        val order = Order(ada, listOf(OrderLine("book", Quantity(2), Price(12.5))), Percent(10.0))
        assertEquals(order, json.decodeFromString<Order>(json.encodeToString(Order.serializer(), order)))
    }
}
