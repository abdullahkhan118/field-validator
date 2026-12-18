package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.KotlinCompilation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** The readable listing of generated code that the plugin writes when a dump directory is configured. */
class GeneratedCodeDumpTest {

    private val source = """
        class User(@Range(min = 18, max = 150) val age: Int, @NotBlank var name: String) {
            @Positive val score: Int = 1
        }
        class Plain(val a: Int)
        fun register(@NotBlank handle: String) = handle
    """.trimIndent()

    @Test
    fun `the dump shows the private validate methods, the init calls and the setter checks`(@TempDir dir: File) {
        val result = Harness.compile(source, dumpDir = dir)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)

        val user = File(dir, "User.kt.txt").readText()
        assertTrue(user.contains("field-validator: generated view of class User"), user)
        assertTrue(user.contains("\$validateConstructorProperties"), "constructor method missing:\n$user")
        assertTrue(user.contains("\$validateBodyProperties"), "body method missing:\n$user")
        assertTrue(user.contains("init {"), "init blocks missing:\n$user")
        assertTrue(user.contains("checkRange(") && user.contains("checkNotBlank(") && user.contains("checkSign("), user)
        // The listing must show the init block calling the method, in the class, with no outside validator.
        assertTrue(Regex("""init \{\s*<this>\.\${'$'}validateConstructorProperties\(\)""").containsMatchIn(user), user)
    }

    @Test
    fun `functions get their own listing and unconstrained classes none`(@TempDir dir: File) {
        Harness.compile(source, dumpDir = dir)
        val function = File(dir, "functions/register.kt.txt")
        assertTrue(function.exists(), "no listing for register: ${dir.walk().toList()}")
        assertTrue(function.readText().contains("checkNotBlank("), function.readText())
        assertFalse(File(dir, "Plain.kt.txt").exists(), "a class without constraints must not be listed")
    }

    @Test
    fun `nothing is written when no dump directory is configured`(@TempDir dir: File) {
        val result = Harness.compile(source)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        assertEquals(emptyList<File>(), dir.listFiles().orEmpty().toList())
    }

    @Test
    fun `compiling again replaces the old listing instead of growing it`(@TempDir dir: File) {
        Harness.compile(source, dumpDir = dir)
        val first = File(dir, "User.kt.txt").readText()
        Harness.compile(source, dumpDir = dir)
        assertEquals(first, File(dir, "User.kt.txt").readText())
    }
}
