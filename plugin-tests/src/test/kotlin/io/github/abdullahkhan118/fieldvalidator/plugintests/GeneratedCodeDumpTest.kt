package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * The KSP-style generated folder: readable Kotlin views of what the plugin added, labelled [FIR] / [IR], plus the
 * compiler's raw dump.
 */
class GeneratedCodeDumpTest {

    private val source = """
        class User(@Range(min = 18, max = 150) val age: Int, @NotBlank var name: String) {
            @Positive val score: Int = 1
        }
        class Account(@Range(min = 1) amount: Int)
        class Plain(val a: Int)
        fun register(@NotBlank handle: String, @Past day: java.time.LocalDate) = handle
    """.trimIndent()

    private fun view(dir: File, name: String) = File(dir, "kotlin/$name")

    @Test
    fun `the class view labels FIR declarations and IR code`(@TempDir dir: File) {
        val result = Harness.compile(source, dumpDir = dir)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)

        val user = view(dir, "User.kt").readText()
        assertFalse(user.contains("package "), "a root-package class has no package line:\n$user")
        assertTrue(user.contains("// [FIR] declared: private fun `\$validateConstructorProperties`(): Unit"), user)
        assertTrue(user.contains("// [FIR] declared: private fun `\$validateBodyProperties`(): Unit"), user)
        assertTrue(user.contains("// [IR] init block inserted right after the constructor properties"), user)
        assertTrue(user.contains("init {\n        `\$validateConstructorProperties`()\n    }"), user)
        assertTrue(
            user.contains("checkRange(className = \"User\", property = \"age\", message = \"\", value = this.age, min = 18L, max = 150L)"),
            user,
        )
        assertTrue(user.contains("checkSign(className = \"User\", property = \"score\", message = \"\", value = this.score, mode = SIGN_POSITIVE)"), user)
        // name is a var: its setter checks every assignment
        assertTrue(user.contains("var name: String\n        set(value) {"), user)
        assertTrue(user.contains("checkNotBlank(className = \"User\", property = \"name\", message = \"\", value = value)"), user)
    }

    @Test
    fun `plain constructor parameters and functions are shown`(@TempDir dir: File) {
        Harness.compile(source, dumpDir = dir)
        val account = view(dir, "Account.kt").readText()
        assertTrue(account.contains("[IR] inserted at the start of the primary constructor"), account)
        assertTrue(account.contains("value = amount, min = 1L, max = Long.MAX_VALUE)"), account)

        val functions = view(dir, "TFunctions.kt").readText()
        assertTrue(functions.contains("fun register(handle: String, day: LocalDate): String {"), functions)
        assertTrue(functions.contains("value = handle)") && functions.contains("mode = TIME_PAST)"), functions)
        assertFalse(view(dir, "Plain.kt").exists(), "a class without constraints must not get a view")
    }

    @Test
    fun `the raw compiler dump is written next to the views`(@TempDir dir: File) {
        Harness.compile(source, dumpDir = dir)
        val raw = File(dir, "ir/User.ir.txt").readText()
        assertTrue(raw.contains("private fun \$validateConstructorProperties()"), raw)
        assertTrue(Regex("""init \{\s*<this>\.\${'$'}validateConstructorProperties\(\)""").containsMatchIn(raw), raw)
    }

    @Test
    fun `every generated view is syntactically valid Kotlin, so editors highlight it`(@TempDir dir: File) {
        Harness.compile(source, dumpDir = dir)
        // Parsed by the real Kotlin compiler (no plugin). Semantic errors are expected (the views are partial),
        // syntax errors are not.
        fun syntaxErrors(name: String, text: String): List<String> {
            val result = KotlinCompilation().apply {
                sources = listOf(SourceFile.kotlin(name, text))
                inheritClassPath = true
            }.compile()
            return result.messages.lines().filter { it.startsWith("e: ") && (it.contains("Syntax error") || it.contains("Expecting")) }
        }
        // Guard: the filter must actually catch a syntax error, otherwise this test proves nothing.
        assertTrue(syntaxErrors("Broken.kt", "class Broken {\n    fun f( {\n").isNotEmpty(), "the syntax-error filter must work")

        val views = File(dir, "kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(views.size >= 3, "expected views, got $views")
        views.forEach { file ->
            assertEquals(emptyList<String>(), syntaxErrors(file.name, file.readText()), "syntax errors in ${file.name}:\n${file.readText()}")
        }
    }

    @Test
    fun `nothing is written when no dump directory is configured`(@TempDir dir: File) {
        val result = Harness.compile(source)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        assertEquals(emptyList<File>(), dir.listFiles().orEmpty().toList())
    }

    @Test
    fun `compiling again replaces the old view instead of growing it`(@TempDir dir: File) {
        Harness.compile(source, dumpDir = dir)
        val first = view(dir, "User.kt").readText()
        val functions = view(dir, "TFunctions.kt").readText()
        Harness.compile(source, dumpDir = dir)
        assertEquals(first, view(dir, "User.kt").readText())
        assertEquals(functions, view(dir, "TFunctions.kt").readText())
    }
}
