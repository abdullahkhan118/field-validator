package io.github.abdullahkhan118.fieldvalidator.k24

import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.jetbrains.kotlin.config.KotlinCompilerVersion
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader

/** compiler-plugin-kotlin-2.4 inside the real Kotlin 2.4 compiler: checks are generated and run. */
class Kotlin24Test {

    private val pluginJar = File(System.getProperty("fieldvalidator.plugin24"))
    private val libraries = System.getProperty("fieldvalidator.classpath").split(File.pathSeparator).map(::File)
    private val stdlib = File(KotlinVersion::class.java.protectionDomain.codeSource.location.toURI())

    private fun compile(dir: File, source: String): Pair<ClassLoader, String> {
        val file = File(dir, "T.kt").apply { writeText("import io.github.abdullahkhan118.fieldvalidator.annotations.*\n$source") }
        val out = File(dir, "out")
        val messages = ByteArrayOutputStream()
        val exit = K2JVMCompiler().exec(
            PrintStream(messages),
            "-no-stdlib", "-no-reflect", "-jvm-target", "17",
            "-classpath", (libraries + stdlib).joinToString(File.pathSeparator),
            "-Xplugin=${pluginJar.absolutePath}",
            "-d", out.absolutePath, file.absolutePath,
        )
        assertEquals(ExitCode.OK, exit, messages.toString())
        return URLClassLoader(arrayOf(out.toURI().toURL()), javaClass.classLoader) to messages.toString()
    }

    private fun ClassLoader.call(name: String): Any? = try {
        loadClass("TKt").getMethod(name).invoke(null)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }

    @Test
    fun `the test really runs the Kotlin 2_4 compiler`() {
        assertTrue(KotlinCompilerVersion.VERSION.startsWith("2.4."), KotlinCompilerVersion.VERSION)
    }

    @Test
    fun `constructor, setter, function and element checks work`(@TempDir dir: File) {
        val (loader, _) = compile(
            dir,
            """
            class User(@Range(min = 18) val age: Int, var tags: List<@NotBlank String> = emptyList()) {
                @Check(message = "too many tags for a minor") private fun rule() = age >= 21 || tags.size < 3
            }
            fun send(@Email to: String) = to
            fun ok() = User(30, listOf("a")).age
            fun young() = User(5)
            fun blankTag() = User(30, listOf("a", " "))
            fun badSet() { User(30).tags = listOf("") }
            fun badRule() = User(18, listOf("a", "b", "c"))
            fun badCall() = send("nope")
            """.trimIndent(),
        )
        assertEquals(30, loader.call("ok"))
        assertEquals("User.age: must be at least 18", assertThrows(ValidationException::class.java) { loader.call("young") }.message)
        assertEquals("User.tags[1]: must not be blank", assertThrows(ValidationException::class.java) { loader.call("blankTag") }.message)
        assertEquals("User.tags[0]: must not be blank", assertThrows(ValidationException::class.java) { loader.call("badSet") }.message)
        assertEquals("User.rule: too many tags for a minor", assertThrows(ValidationException::class.java) { loader.call("badRule") }.message)
        assertEquals("send.to: must be a valid email address", assertThrows(ValidationException::class.java) { loader.call("badCall") }.message)
    }
}
