package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.call
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

/** Properties declared in the class body: checked after initialization and on every assignment. */
class BodyPropertiesTest {

    @Test
    fun `initial values of body properties are checked`() {
        val result = Harness.compileOk(
            """
            class Config(val seed: Int) {
                @Range(min = 1, max = 10) val retries: Int = seed
                @NotBlank val name: String = "x".repeat(seed)
            }
            fun ok() = Config(3)
            fun badRetries() = Config(20)
            fun badName() = Config(0)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("Config.retries: must be in 1..10", result.assertViolation("badRetries").message)
        assertEquals("Config.retries: must be in 1..10", result.assertViolation("badName").message)
    }

    @Test
    fun `body vars are checked on assignment and keep the old value`() {
        val result = Harness.compileOk(
            """
            class Box {
                @Range(min = 0, max = 10) var n: Int = 5
                @field:Size(max = 2) var tags: List<String> = emptyList()
            }
            fun ok(): Int { val b = Box(); b.n = 7; return b.n }
            fun bad() { Box().n = 11 }
            fun badTags() { Box().tags = listOf("a", "b", "c") }
            fun unchanged(): Int {
                val b = Box()
                try { b.n = -1 } catch (e: IllegalArgumentException) { }
                return b.n
            }
            """.trimIndent(),
        )
        assertEquals(7, result.call("ok"))
        assertEquals("Box.n: must be in 0..10", result.assertViolation("bad").message)
        result.assertViolation("badTags")
        assertEquals(5, result.call("unchanged"))
    }

    @Test
    fun `lateinit properties are checked on assignment only`() {
        val result = Harness.compileOk(
            """
            class Holder {
                @NotBlank lateinit var name: String
            }
            fun ok(): String { val h = Holder(); h.name = "Ada"; return h.name }
            fun bad() { Holder().name = " " }
            fun neverAssigned() = Holder()
            """.trimIndent(),
        )
        assertEquals("Ada", result.call("ok"))
        result.assertViolation("bad")
        result.assertValid("neverAssigned")
    }

    @Test
    fun `fields populated by secondary constructors are validated`() {
        val result = Harness.compileOk(
            """
            class Person {
                @NotBlank val name: String
                @Range(min = 0, max = 150) val age: Int
                constructor(name: String, age: Int) { this.name = name; this.age = age }
                constructor(name: String) : this(name, 18)
            }
            fun ok() = Person("Ada", 36)
            fun okShort() = Person("Ada")
            fun badName() = Person(" ", 36)
            fun badAge() = Person("Ada", 300)
            fun badShort() = Person("")
            """.trimIndent(),
        )
        result.assertValid("ok"); result.assertValid("okShort")
        assertEquals("Person.name: must not be blank", result.assertViolation("badName").message)
        assertEquals("Person.age: must be in 0..150", result.assertViolation("badAge").message)
        result.assertViolation("badShort")
    }

    @Test
    fun `constructor properties are validated before the body initializers run`() {
        val result = Harness.compileOk(
            """
            var initializerRan = false
            class Order(@Range(min = 1) val quantity: Int) {
                val doubled: Int = run { initializerRan = true; quantity * 2 }
                @Range(max = 100) val total: Int = doubled
            }
            fun invalidQuantity() = Order(0)
            fun bodyViolation() = Order(60)
            fun ranInitializer() = initializerRan
            """.trimIndent(),
        )
        result.assertViolation("invalidQuantity")
        assertEquals(false, result.call("ranInitializer"), "the init block must run before the body initializers")
        assertEquals("Order.total: must be at most 100", result.assertViolation("bodyViolation").message)
    }

    @ParameterizedTest
    @EnumSource(value = PluginOrder::class, names = ["SERIALIZATION_FIRST", "OURS_FIRST"])
    fun `decoding checks body properties in both plugin orders`(order: PluginOrder) {
        val result = Harness.compileOk(
            """
            import kotlinx.serialization.Serializable
            import kotlinx.serialization.json.Json
            @Serializable class S(val a: Int) {
                @Range(min = 1, max = 10) var b: Int = 5
            }
            fun ok() = Json.decodeFromString<S>("{\"a\":1,\"b\":7}").b
            fun bad() = Json.decodeFromString<S>("{\"a\":1,\"b\":99}")
            fun defaulted() = Json.decodeFromString<S>("{\"a\":1}").b
            """.trimIndent(),
            order,
        )
        assertEquals(7, result.call("ok"))
        assertEquals(5, result.call("defaulted"))
        result.assertViolation("bad")
    }

    @Test
    fun `inheritance checks superclass body properties first`() {
        val result = Harness.compileOk(
            """
            open class Base { @Range(min = 1) open val x: Int = 0 }
            class Derived : Base() { @Range(max = 5) val y: Int = 9 }
            fun badBoth() = Derived()
            """.trimIndent(),
        )
        assertEquals("Base.x: must be at least 1", result.assertViolation("badBoth").message)
    }
}
