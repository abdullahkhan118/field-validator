package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.LocalDate

class ShowcaseTest {

    private fun product(
        slug: String = "difference-engine", title: String = "Difference Engine", tags: List<String> = listOf("math"),
        currency: String = "GBP", price: Double = 99.5, stock: Int = 3, rating: Int = 5, weight: Long = 100,
        status: String = "PUBLISHED", email: String = "help@example.com", created: LocalDate = LocalDate.of(2020, 1, 1),
        terms: Boolean = true,
    ) = Product(slug, title, tags, currency, price, stock, rating, weight, status, email, created, terms)

    private fun field(block: () -> Any): String =
        assertThrows(ValidationException::class.java) { block() }.result.errors.single().field

    @Test
    fun `valid product`() {
        assertEquals("difference-engine", product().slug)
    }

    @Test
    fun `every constraint on Product rejects a bad value`() {
        assertEquals("slug", field { product(slug = "not a slug!") })
        assertEquals("title", field { product(title = "  ") })
        assertEquals("tags", field { product(tags = emptyList()) })
        assertEquals("tags", field { product(tags = List(6) { "t" }) })
        assertEquals("currency", field { product(currency = "GB") })
        assertEquals("price", field { product(price = 0.0) })
        assertEquals("stock", field { product(stock = -1) })
        assertEquals("rating", field { product(rating = 6) })
        assertEquals("weightGrams", field { product(weight = 0) })
        assertEquals("status", field { product(status = "DELETED") })
        assertEquals("supportEmail", field { product(email = "nope") })
        assertEquals("createdOn", field { product(created = LocalDate.now().plusDays(1)) })
        assertEquals("termsAccepted", field { product(terms = false) })
    }

    @Test
    fun `Team validates its own list and the users inside it`() {
        val user = User("Ada Lovelace", "ada@example.com", 36, "ADMIN")
        assertEquals(1, Team("Engine", listOf(user)).members.size)
        assertEquals("members", field { Team("Engine", emptyList()) })
        assertEquals("members", field { Team("Engine", List(11) { user }) })
        assertEquals("name", field { Team(" ", listOf(user)) })
        assertEquals("age", field { Team("Engine", listOf(user.copy(age = 5))) })
    }

    @Test
    fun `function parameters are checked on entry`() {
        assertEquals("moved 25.0 from a to b", transfer("a", "b", 25.0))
        assertEquals("to", field { transfer("a", " ", 25.0) })
        assertEquals("amount", field { transfer("a", "b", 0.0) })
        val account = Account(100)
        assertEquals(70, account.withdraw(30))
        assertEquals("cents", field { account.withdraw(0) })
        assertEquals(70, account.balanceCents, "an invalid call must not run the body")
        assertEquals("price", field { total(listOf(1.0, -2.0)) })
        assertEquals(3.0, total(listOf(1.0, 2.0)))
    }

    @Test
    fun `a constrained var rejects invalid assignments and keeps its value`() {
        val account = Account(100)
        assertEquals("balanceCents", field { account.withdraw(500) })
        assertEquals("balanceCents", field { account.balanceCents = -1 })
        assertEquals(100, account.balanceCents)
        account.balanceCents = 40
        assertEquals(40, account.balanceCents)
    }

    @Test
    fun `properties declared in the class body are validated`() {
        assertEquals(5, Settings("prod", 5).retries)
        assertEquals("label", field { Settings(" ") })
        assertEquals("retries", field { Settings("prod", 99) })
        val settings = Settings("prod")
        assertEquals("retries", field { settings.retries = 0 })
        assertEquals(3, settings.retries)
    }

    @Test
    fun `elements, keys and values are each checked`() {
        assertEquals(2, Mailing(listOf("a@b.co", "c@d.co"), mapOf("urgent" to 5)).recipients.size)
        val bad = assertThrows(ValidationException::class.java) { Mailing(listOf("a@b.co", "nope")) }
        assertEquals("Mailing.recipients[1]: must be a valid email address", bad.message)
        val badValue = assertThrows(ValidationException::class.java) { Mailing(listOf("a@b.co"), mapOf("urgent" to 9)) }
        assertEquals("Mailing.priorities.values[0]: must be in 1..5", badValue.message)
    }

    @Test
    fun `custom constraints work like built-in ones`() {
        assertEquals("GB82 WEST 1234 5698 7654 32", Payee("Ada", "GB82 WEST 1234 5698 7654 32").account)
        val bad = assertThrows(ValidationException::class.java) { Payee("Ada", "GB00 WEST 1234 5698 7654 32") }
        assertEquals("Payee.account: must be a valid IBAN", bad.message)
    }
}
