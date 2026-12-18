package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import io.github.abdullahkhan118.fieldvalidator.compilerplugin.ValidatedCompilerPluginRegistrar
import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlinx.serialization.compiler.extensions.SerializationComponentRegistrar
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import java.lang.reflect.InvocationTargetException

/** The order the two compiler plugins are registered in (it decides which one runs first). */
@OptIn(ExperimentalCompilerApi::class)
enum class PluginOrder(val registrars: () -> List<CompilerPluginRegistrar>) {
    OURS_ONLY({ listOf(ValidatedCompilerPluginRegistrar()) }),
    SERIALIZATION_FIRST({ listOf(SerializationComponentRegistrar(), ValidatedCompilerPluginRegistrar()) }),
    OURS_FIRST({ listOf(ValidatedCompilerPluginRegistrar(), SerializationComponentRegistrar()) }),
}

/** Compiles a snippet (one file, `T.kt`) with the plugin and lets tests call its top-level functions. */
@OptIn(ExperimentalCompilerApi::class)
object Harness {
    /** Imports every snippet gets for free. */
    private const val PRELUDE = """import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.int.Range as IntRange
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.int.Distinct as IntDistinct
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.long.Range as LongRange
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.long.Distinct as LongDistinct
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.double.Range as DoubleRange
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.double.Distinct as DoubleDistinct
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.float.Range as FloatRange
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.float.Distinct as FloatDistinct
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.short.Range as ShortRange
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.short.Distinct as ShortDistinct
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.byte.Range as ByteRange
import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.byte.Distinct as ByteDistinct
import io.github.abdullahkhan118.fieldvalidator.annotations.string.Pattern
import io.github.abdullahkhan118.fieldvalidator.annotations.string.Distinct
"""

    /** Lines of [PRELUDE] before the snippet starts (the snippet's line 1 is `preludeLineCount() + 1`). */
    fun preludeLineCount(): Int = PRELUDE.count { it == '\n' }

    fun compile(
        source: String,
        order: PluginOrder = PluginOrder.OURS_ONLY,
        withPlugin: Boolean = true,
    ): JvmCompilationResult = KotlinCompilation().apply {
        sources = listOf(SourceFile.kotlin("T.kt", PRELUDE + source))
        inheritClassPath = true
        verbose = false
        if (withPlugin) compilerPluginRegistrars = order.registrars() else if (order != PluginOrder.OURS_ONLY) {
            compilerPluginRegistrars = listOf(SerializationComponentRegistrar())
        }
    }.compile()

    /** Compiles [source] and asserts it succeeded. */
    fun compileOk(source: String, order: PluginOrder = PluginOrder.OURS_ONLY): JvmCompilationResult {
        val result = compile(source, order)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        return result
    }

    /** Calls top-level function [name] of the snippet; rethrows what it threw (unwrapped). */
    fun JvmCompilationResult.call(name: String, vararg args: Any?): Any? {
        val method = classLoader.loadClass("TKt").declaredMethods.single { it.name == name }
        try {
            return method.invoke(null, *args)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    /** Asserts that calling [name] throws [ValidationException] and returns it. */
    fun JvmCompilationResult.assertViolation(name: String, vararg args: Any?): ValidationException =
        assertThrows(ValidationException::class.java) { call(name, *args) }

    /** Asserts that calling [name] succeeds. */
    fun JvmCompilationResult.assertValid(name: String, vararg args: Any?) {
        try {
            call(name, *args)
        } catch (e: ValidationException) {
            throw AssertionError("expected $name to be valid but got: ${e.message}", e)
        }
    }

    fun assertCompileError(source: String, vararg expectedInMessages: String): JvmCompilationResult {
        val result = compile(source)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, result.messages)
        expectedInMessages.forEach { assertTrue(result.messages.contains(it), "expected \"$it\" in:\n${result.messages}") }
        return result
    }
}
