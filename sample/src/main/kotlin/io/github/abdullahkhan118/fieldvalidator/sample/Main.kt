// The demo passes invalid values on purpose to show the exceptions.
@file:Suppress("CONSTANT_VIOLATES_CONSTRAINT")

package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** Shows valid and invalid objects, copy(), JSON decoding, many constraint kinds and a list of users. */
fun main() {
    val ada = User(name = "Ada Lovelace", email = "ada@example.com", age = 36, role = "ADMIN")
    println("valid:        $ada")

    attempt("invalid:      ") { User(name = "1", email = "ada@example.com", age = 36, role = "ADMIN") }
    attempt("bad e-mail:   ") { User(name = "Ada", email = "not-an-email", age = 36, role = "ADMIN") }
    attempt("copy():       ") { ada.copy(age = 500) }

    val json = Json { ignoreUnknownKeys = true }
    println("decoded:      " + json.decodeFromString<User>("""{"name":"Alan Turing","email":"alan@example.com","age":41,"role":"USER"}"""))
    attempt("decoding:     ") { json.decodeFromString<User>("""{"name":"Alan Turing","email":"alan@example.com","age":3,"role":"USER"}""") }

    println("team:         " + Team("Analytical Engine", listOf(ada)).members.size + " member(s)")
    attempt("empty team:   ") { Team("Analytical Engine", emptyList()) }
    attempt("blank name:   ") { Team("   ", listOf(ada)) }

    val product = { price: Double, stock: Int, tags: List<String>, slug: String ->
        Product(
            slug = slug, title = "Difference Engine", tags = tags, currency = "GBP", price = price, stock = stock,
            rating = 5, weightGrams = 250_000, status = "PUBLISHED", supportEmail = "help@example.com",
            createdOn = LocalDate.of(2020, 1, 1), termsAccepted = true,
        )
    }
    println("product:      " + product(99.5, 3, listOf("math"), "difference-engine").slug)
    attempt("free product: ") { product(0.0, 3, listOf("math"), "difference-engine").slug }
    attempt("no tags:      ") { product(99.5, 3, emptyList(), "difference-engine").slug }
    attempt("bad slug:     ") { product(99.5, 3, listOf("math"), "difference engine!").slug }
    attempt("negative stock") { product(99.5, -1, listOf("math"), "difference-engine").slug }

    println("transfer:     " + transfer("alice", "bob", 25.0))
    attempt("bad transfer: ") { transfer("alice", " ", 25.0) }
    attempt("zero amount:  ") { transfer("alice", "bob", 0.0) }
    val account = Account(1_000)
    println("withdraw:     " + account.withdraw(300))
    attempt("withdraw -5:  ") { account.withdraw(-5) }
    attempt("local fun:    ") { total(listOf(1.0, -2.0)) }
    println("settings:     " + Settings("prod", 5).retries)
    attempt("blank label:  ") { Settings(" ") }
    attempt("retries 99:   ") { Settings("prod", 99) }
    attempt("set retries:  ") { Settings("prod").retries = 0 }
    // Reusable validated types (value classes): the rule is declared once and travels with the type.
    val customer = Customer(Username("ada_l"), EmailAddress("ada@example.com"), Age(36), CountryCode("GB"))
    println("customer:     " + customer.username.value + " <" + customer.email.value + ">")
    println("welcome:      " + sendWelcome(customer.email, customer.username))
    attempt("bad email:    ") { EmailAddress("ada-at-example") }
    attempt("bad username: ") { Username("Ada Lovelace") }
    attempt("age 200:      ") { Age(200) }
    val order = Order(customer, listOf(OrderLine("book", Quantity(2), Price(12.5))), Percent(10.0))
    println("order total:  " + order.total)
    attempt("free item:    ") { OrderLine("book", Quantity(1), Price(0.0)) }
    attempt("empty order:  ") { Order(customer, emptyList()) }
    attempt("json email:   ") {
        json.decodeFromString<Customer>("""{"username":"ada_l","email":"nope","age":36,"country":"GB"}""")
    }
    attempt("overdraw:     ") { account.withdraw(5_000) }
    attempt("set balance:  ") { account.balanceCents = -1 }
    println("balance:      " + account.balanceCents + " (unchanged by the rejected assignments)")
}

private fun attempt(label: String, block: () -> Any) {
    try {
        println(label + block())
    } catch (e: ValidationException) {
        // The message names class, property and constraint, never the offending value.
        println("$label rejected -> ${e.message}")
    }
}
