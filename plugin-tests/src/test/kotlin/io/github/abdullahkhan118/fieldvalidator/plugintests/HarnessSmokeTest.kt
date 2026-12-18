package io.github.abdullahkhan118.fieldvalidator.plugintests

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import io.github.abdullahkhan118.fieldvalidator.compilerplugin.ValidatedCompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Proves the kctfork harness runs on the pinned Kotlin version with our plugin registered. */
@OptIn(ExperimentalCompilerApi::class)
class HarnessSmokeTest {
    @Test
    fun `plain class compiles with the plugin registered`() {
        val result = KotlinCompilation().apply {
            sources = listOf(SourceFile.kotlin("A.kt", "class A(val x: Int)"))
            compilerPluginRegistrars = listOf(ValidatedCompilerPluginRegistrar())
            inheritClassPath = true
        }.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
    }
}
