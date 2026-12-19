package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.lang.reflect.InvocationTargetException

/** `testsDir`: boundary tests generated for constrained classes, which compile and pass. */
class GeneratedTestsTest {

    private val source = """
        class Order(@Range(min = 1, max = 99) val quantity: Int, @NotBlank val sku: String, val note: String = "x", @DecimalRange(min = 0.0, minInclusive = false) val price: Double = 1.0)
        class Code(@Size(min = 2, max = 4) val value: String, @OneOf(strings = ["A", "B"]) val kind: String)
        class Patterned(@Pattern("[0-9]{3}") val digits: String)
        class WithDefault(@Pattern("[0-9]{3}") val digits: String = "123", @Positive val n: Long)
        private class Hidden(@Positive val n: Int)
    """.trimIndent()

    @Test
    fun `tests are generated for testable classes only`(@TempDir dir: File) {
        val result = Harness.compile(source, testsDir = dir)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        val files = dir.listFiles()!!.map { it.name }.sorted()
        assertEquals(listOf("CodeConstraintsTest.kt", "OrderConstraintsTest.kt", "WithDefaultConstraintsTest.kt"), files)
        val order = File(dir, "OrderConstraintsTest.kt").readText()
        assertTrue(order.contains("fun `quantity = 0 is rejected`()"), order)
        assertTrue(order.contains("fun `quantity = 99 is accepted`()"), order)
        assertTrue(order.contains("fun `sku = \" \" is rejected`()"), order)
        assertTrue(order.contains("fun `price = 0_0 is rejected`()"), order)
        assertFalse(order.contains("note ="), "parameters with defaults are left out:\n$order")
    }

    @Test
    fun `the generated tests compile and pass`(@TempDir dir: File) {
        Harness.compile(source, testsDir = dir)
        val generated = dir.listFiles()!!.map { SourceFile.kotlin(it.name, it.readText()) }
        val result = Harness.compile(source, extraSources = generated)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        var ran = 0
        listOf("OrderConstraintsTest", "CodeConstraintsTest", "WithDefaultConstraintsTest").forEach { name ->
            val type = result.classLoader.loadClass(name)
            val instance = type.getDeclaredConstructor().newInstance()
            type.declaredMethods.filter { it.annotations.any { a -> a.annotationClass.simpleName == "Test" } }
                .forEach { method ->
                    try {
                        method.invoke(instance)
                    } catch (e: InvocationTargetException) {
                        throw AssertionError("$name.${method.name} failed", e.targetException)
                    }
                    ran++
                }
        }
        assertTrue(ran >= 15, "ran $ran tests")
    }
}
