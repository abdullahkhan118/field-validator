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
}
