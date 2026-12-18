package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

/** The validation lives inside the class as private members declared by the FIR extension. */
class GeneratedMembersTest {

    private fun generated(source: String, className: String): List<java.lang.reflect.Method> {
        val result = Harness.compileOk(source)
        return result.classLoader.loadClass(className).declaredMethods.filter { it.name.startsWith("\$validate") }
    }

    @Test
    fun `a class with constrained constructor properties gets one private validate method`() {
        val methods = generated("class User(@Range(min = 18) val age: Int, @NotBlank val name: String)", "User")
        assertEquals(listOf("\$validateConstructorProperties"), methods.map { it.name })
        assertTrue(Modifier.isPrivate(methods.single().modifiers), "the validate method must be private")
    }

    @Test
    fun `body properties get their own private method`() {
        val methods = generated(
            "class A(@Range(min = 1) val x: Int) { @Positive val y: Int = 1 }", "A",
        )
        assertEquals(setOf("\$validateConstructorProperties", "\$validateBodyProperties"), methods.map { it.name }.toSet())
        assertTrue(methods.all { Modifier.isPrivate(it.modifiers) })
    }

    @Test
    fun `classes without constraints get nothing`() {
        assertEquals(emptyList<String>(), generated("class Plain(val a: Int) { val b = 2 }", "Plain").map { it.name })
    }

    @Test
    fun `an aliased annotation import still works through the IR fallback`() {
        val result = Harness.compileOk(
            """
            import io.github.abdullahkhan118.fieldvalidator.annotations.Range as Between
            class A(@Between(min = 1, max = 3) val n: Int)
            fun bad() = A(9)
            """.trimIndent(),
        )
        result.assertViolation("bad")
        assertEquals(1, result.classLoader.loadClass("A").declaredMethods.count { it.name == "\$validateConstructorProperties" })
    }

    @Test
    fun `generated methods exist once even when FIR and IR both could create them`() {
        val methods = generated("class A(@Range(min = 1) val n: Int)", "A")
        assertEquals(1, methods.size)
    }
}
