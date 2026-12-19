package io.github.abdullahkhan118.fieldvalidator.compilerplugin.ide

import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/**
 * Runs the real Kotlin 2.5 compiler (the version the IntelliJ 2026.3 editor runs, 2.5.0-ij263, plain non-shaded packaging) with the
 * FIR-only jar as a plugin, exactly what the editor does when FieldValidatorFirPluginProvider hands it the jar.
 */
class IdeFirJarTest {

    private val firJar = File(System.getProperty("fieldvalidator.firJar"))
    private val annotationSources = File(System.getProperty("fieldvalidator.annotationsSources"))
    private val stdlib = File(KotlinVersion::class.java.protectionDomain.codeSource.location.toURI())

    private class Result(val exitCode: ExitCode, val messages: String)

    private fun compile(
        dir: File,
        source: String,
        withPlugin: Boolean = true,
        options: List<String> = emptyList(),
        extraArgs: List<String> = emptyList(),
    ): Result {
        val file = File(dir, "T.kt").apply { writeText(source) }
        val out = ByteArrayOutputStream()
        val args = buildList {
            add("-no-stdlib"); add("-no-reflect")
            add("-classpath"); add(stdlib.absolutePath)
            add("-d"); add(File(dir, "out").absolutePath)
            if (withPlugin) add("-Xplugin=${firJar.absolutePath}")
            options.forEach { add("-P"); add("plugin:io.github.abdullahkhan118.fieldvalidator.compilerplugin:$it") }
            addAll(extraArgs)
            add(file.absolutePath)
            add(annotationSources.absolutePath)
        }
        val exit = K2JVMCompiler().exec(PrintStream(out), *args.toTypedArray())
        return Result(exit, out.toString())
    }

    private val imports = "import io.github.abdullahkhan118.fieldvalidator.annotations.*\n"

    @Test
    fun `the jar is a FIR-only compiler plugin for the plain compiler`() {
        assertTrue(firJar.isFile, "missing $firJar")
        java.util.zip.ZipFile(firJar).use { zip ->
            assertTrue(zip.getEntry("META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar") != null)
            assertTrue(zip.getEntry("io/github/abdullahkhan118/fieldvalidator/compilerplugin/ValidationDeclarationGenerator.class") != null)
            // No IR code: the editor never runs the backend.
            assertTrue(zip.getEntry("io/github/abdullahkhan118/fieldvalidator/compilerplugin/ValidatedIrGenerationExtension.class") == null)
        }
        // Nothing may reference the shaded IntelliJ classes of kotlin-compiler-embeddable: the IDE does not have them.
        val bytes = java.util.zip.ZipFile(firJar).use { zip ->
            zip.entries().asSequence().filter { it.name.endsWith(".class") }.map { zip.getInputStream(it).readBytes() }.toList()
        }
        assertFalse(bytes.any { String(it, Charsets.ISO_8859_1).contains("org/jetbrains/kotlin/com/intellij") })
    }

    @Test
    fun `constraint compile errors are reported by the 2_5 compiler`(@TempDir dir: File) {
        val result = compile(
            dir,
            imports + """
                class A(@Pattern("[a-") val s: String)
                class B(@Range(min = 1) val n: String)
                class C(@Range(min = 9, max = 1) val n: Int)
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, result.exitCode, result.messages)
        assertTrue(result.messages.contains("invalid regular expression", ignoreCase = true), result.messages)
        assertTrue(result.messages.contains("@Range applies to Byte, Short, Int, Long or BigInteger"), result.messages)
        assertTrue(result.messages.contains("@Range min (9) is greater than max (1)"), result.messages)
    }

    @Test
    fun `the FIR extension declares the private validate member`(@TempDir dir: File) {
        // Inside the class, the generated member resolves; an unrelated error stops compilation before the
        // backend (which the editor never runs either).
        val source = imports + """
            class User(@Range(min = 18) val age: Int) {
                fun peek() = validate()
            }
            val stop: Int = "not an int"
        """.trimIndent()
        val result = compile(dir, source)
        assertFalse(result.messages.contains("unresolved reference", ignoreCase = true), "the member must be declared:\n${result.messages}")
        assertTrue(result.messages.contains("type mismatch", ignoreCase = true), result.messages)

        // Without the plugin the same call does not resolve: the declaration really comes from our FIR jar.
        val without = compile(File(dir, "without").apply { mkdirs() }, source, withPlugin = false)
        assertTrue(without.messages.contains("unresolved reference", ignoreCase = true), without.messages)
    }

    @Test
    fun `the generated member is private to the class`(@TempDir dir: File) {
        val result = compile(
            dir,
            imports + """
                class User(@Range(min = 18) val age: Int)
                fun outside(u: User) = u.validate()
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, result.exitCode, result.messages)
        assertTrue(result.messages.contains("private"), result.messages)
    }

    @Test
    fun `the requireMessages option from the module reaches the editor's checks`(@TempDir dir: File) {
        val source = imports + "class A(@Range(min = 1) val n: Int, @Email(message = \"Bad email\") val e: String)\n"
        val strict = compile(dir, source, options = listOf("requireMessages=true"))
        assertEquals(ExitCode.COMPILATION_ERROR, strict.exitCode, strict.messages)
        assertTrue(strict.messages.contains("@Range needs a message"), strict.messages)
        assertFalse(strict.messages.contains("@Email needs a message"), strict.messages)

        val default = compile(File(dir, "default").apply { mkdirs() }, source)
        assertFalse(default.messages.contains("needs a message"), default.messages)
    }

    @Test
    fun `constant arguments that violate a constraint are reported`(@TempDir dir: File) {
        // The command-line compiler prints no warnings once there is an error, and this FIR-only jar cannot run the
        // backend: -Werror turns the warning into an error, which stops before the backend and is printed. The editor
        // shows the warning as is.
        val result = compile(dir, imports + "class A(@Range(min = 18) val age: Int)\nfun f() = A(5)\n", options = emptyList(), extraArgs = listOf("-Werror"))
        assertTrue(result.messages.contains("this value violates @Range (must be at least 18)", ignoreCase = true), result.messages)
    }
}
