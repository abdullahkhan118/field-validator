package io.github.abdullahkhan118.fieldvalidator.plugintests.spike

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.JvmCompilationResult
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.isNullableAny
import org.jetbrains.kotlin.ir.util.properties
import com.tschuchort.compiletesting.SourceFile
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.symbols.impl.IrAnonymousInitializerSymbolImpl
import org.jetbrains.kotlin.ir.declarations.IrDeclarationContainer
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.util.constructors
import org.jetbrains.kotlin.ir.util.dump
import org.jetbrains.kotlin.ir.util.kotlinFqName
import org.jetbrains.kotlin.ir.util.parentAsClass
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlinx.serialization.compiler.extensions.SerializationComponentRegistrar
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/** Throwaway spike: findings are recorded in docs/design-notes.md. */
@OptIn(ExperimentalCompilerApi::class, UnsafeDuringIrConstructionAPI::class)
class SpikeTest {

    /** Traces annotations visible in IR and inserts a println at the end of every constructor. */
    class TraceExtension(private val log: StringBuilder, private val dumpClass: String? = null) : IrGenerationExtension {
        override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
            val println = pluginContext.finderForBuiltins()
                .findFunctions(CallableId(FqName("kotlin.io"), Name.identifier("println")))
                .first { it.owner.parameters.singleOrNull()?.type?.isNullableAny() == true }
            moduleFragment.files.forEach { visit(it, println, pluginContext) }
        }

        private fun visit(c: IrDeclarationContainer, println: org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol, ctx: IrPluginContext) {
            c.declarations.filterIsInstance<IrClass>().forEach { cls ->
                val name = cls.name.asString()
                cls.constructors.forEach { ctor ->
                    val paramNote = ctor.parameters.joinToString { p ->
                        "${p.name}[${p.annotations.joinToString { it.type.classFqName?.shortName().toString() }}]"
                    }
                    log.appendLine("CTOR $name(${paramNote}) primary=${ctor.isPrimary}")
                    val body = ctor.body as? IrBlockBody ?: return@forEach
                    val b = DeclarationIrBuilder(ctx, ctor.symbol)
                    body.statements.add(b.irCall(println).apply { arguments[0] = b.irString("TRACE ctor of $name primary=${ctor.isPrimary} params=${ctor.parameters.size}") })
                }
                cls.properties.forEach { p ->
                    log.appendLine("PROP $name.${p.name} annotations=[${p.annotations.joinToString { it.type.classFqName?.shortName().toString() }}] " +
                        "field=[${p.backingField?.annotations?.joinToString { it.type.classFqName?.shortName().toString() }}]")
                }
                if (name == dumpClass) log.appendLine(cls.dump())
                visit(cls, println, ctx)
            }
        }
    }

    /** Adds an `init { println(..) }` block (IrAnonymousInitializer) to every class. */
    class InitExtension : IrGenerationExtension {
        override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
            val println = pluginContext.finderForBuiltins()
                .findFunctions(CallableId(FqName("kotlin.io"), Name.identifier("println")))
                .first { it.owner.parameters.singleOrNull()?.type?.isNullableAny() == true }
            fun visit(c: IrDeclarationContainer) {
                c.declarations.filterIsInstance<IrClass>().toList().forEach { cls ->
                    if (cls.name.asString() in setOf("S", "V", "P") ) {
                        val init = pluginContext.irFactory.createAnonymousInitializer(
                            -1, -1, IrDeclarationOrigin.DEFINED, IrAnonymousInitializerSymbolImpl(cls.symbol), false)
                        init.parent = cls
                        val b = DeclarationIrBuilder(pluginContext, init.symbol)
                        init.body = pluginContext.irFactory.createBlockBody(-1, -1).also { body ->
                            body.statements.add(b.irCall(println).apply { arguments[0] = b.irString("INIT-BLOCK of ${cls.name}") })
                        }
                        cls.declarations.add(init)
                    }
                    visit(cls)
                }
            }
            moduleFragment.files.forEach { visit(it) }
        }
    }

    class Registrar(private val ext: IrGenerationExtension) : CompilerPluginRegistrar() {
        override val supportsK2 = true
        override val pluginId = "spike"
        override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
            IrGenerationExtension.registerExtension(ext)
        }
    }

    private fun compile(source: String, serializationFirst: Boolean?, dump: String? = null, log: StringBuilder, useInit: Boolean = false): JvmCompilationResult {
        val trace = Registrar(if (useInit) InitExtension() else TraceExtension(log, dump))
        return KotlinCompilation().apply {
            sources = listOf(SourceFile.kotlin("T.kt", source))
            inheritClassPath = true
            compilerPluginRegistrars = when (serializationFirst) {
                null -> listOf(trace)
                true -> listOf(SerializationComponentRegistrar(), trace)
                false -> listOf(trace, SerializationComponentRegistrar())
            }
        }.compile()
    }

    private fun run(result: JvmCompilationResult, main: String): String {
        val out = ByteArrayOutputStream()
        val old = System.out
        System.setOut(PrintStream(out))
        try {
            result.classLoader.loadClass("TKt").getMethod(main).invoke(null)
        } finally { System.setOut(old) }
        return out.toString()
    }

    private val report = StringBuilder()
    private fun note(s: String) { report.appendLine(s); println(s) }

    @Test
    fun spike() {
        val retention = """
            import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.int.Range
            class P(@Range(min = 1, max = 2) val a: Int, @property:Range(min = 1) val b: Int, @field:Range(max = 5) private val c: Int, @Range(min = 0) d: Int)
            fun go() { P(1, 1, 1, 1) }
        """.trimIndent()
        var log = StringBuilder()
        var r = compile(retention, null, log = log)
        note("### Q1 retention: exit=${r.exitCode}\n$log\nRUN OUTPUT: " + run(r, "go"))

        val ser = """
            import kotlinx.serialization.*
            import kotlinx.serialization.json.Json
            import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.int.Range
            @Serializable class S(@Range(min = 1, max = 10) val a: Int)
            fun go() { println("direct:"); S(5); println("decode:"); Json.decodeFromString<S>("{\"a\":99}") }
        """.trimIndent()
        for (first in listOf(true, false)) {
            log = StringBuilder()
            r = compile(ser, first, dump = "S", log = log)
            note("### Q2/Q4 serialization, serializationFirst=$first: exit=${r.exitCode}\n${log.lines().filter { it.startsWith("CTOR") || it.startsWith("PROP") }.joinToString("\n")}\nRUN OUTPUT: " + run(r, "go"))
            if (first) File("build/spike-S-dump.txt").writeText(log.toString())
        }

        val vc = """
            import io.github.abdullahkhan118.fieldvalidator.annotations.numeric.int.Range
            @JvmInline value class V(@Range(min = 1, max = 10) val a: Int)
            fun go() { val v = V(5); println("v=" + v.a) }
        """.trimIndent()
        log = StringBuilder()
        r = compile(vc, null, log = log)
        note("### Q3 value class: exit=${r.exitCode}\n${log.lines().filter { it.startsWith("CTOR") }.joinToString("\n")}\nRUN OUTPUT: " + run(r, "go"))
        for (first in listOf(true, false)) {
            log = StringBuilder()
            r = compile(ser, first, log = log, useInit = true)
            note("### INIT-BLOCK approach, serialization, serializationFirst=$first: exit=${r.exitCode}\nRUN OUTPUT: " + run(r, "go"))
        }
        log = StringBuilder()
        r = compile(vc, null, log = log, useInit = true)
        note("### INIT-BLOCK approach, value class: exit=${r.exitCode}\nRUN OUTPUT: " + run(r, "go"))
        File("build/spike-report.txt").writeText(report.toString())
    }
}
