package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrarAdapter

/**
 * The entry point `kotlinc` loads for this plugin, discovered via the
 * `META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar` file —
 * the compiler-plugin equivalent of KSP's `SymbolProcessorProvider` service registration
 * (see `:processor`'s `ValidatorProcessorProvider`). Nothing else in the compiler ever calls
 * into this plugin except through this class.
 *
 * A [CompilerPluginRegistrar] can register several *kinds* of extension — this plugin registers
 * two:
 * - [IrGenerationExtension] ([ValidatedIrGenerationExtension]), which lets us walk and mutate
 *   the compiler's in-memory IR tree after resolution but before bytecode is emitted (this is
 *   what injects `<ClassName>Validator.validate(this)` into each constructor).
 * - A FIR checkers extension ([ValidatedFirExtensionRegistrar] /
 *   [ValidatedFirCheckersExtension]), which participates in the *type-checking* phase itself to
 *   report a real compile error when a constraint annotation is applied to a property of the
 *   wrong type. See [ValidatedFirCheckers.kt][ValidatedFirExtensionRegistrar]'s KDoc for why
 *   that specifically needs to be FIR rather than IR or KSP.
 *
 * For the bigger picture — why a compiler plugin is even necessary here, how it composes with
 * the `:processor` KSP module, and the local mavenLocal-publish workflow this module's Gradle
 * setup requires — see `.claude/references/compiler-plugins.md`.
 */
@OptIn(ExperimentalCompilerApi::class)
class ValidatedCompilerPluginRegistrar : CompilerPluginRegistrar() {

    /**
     * `true` opts this plugin into the K2 frontend — required for our FIR checkers extension to
     * run at all, since K2 requires plugins to explicitly declare they're compatible with it
     * rather than assuming K1 semantics.
     */
    override val supportsK2: Boolean = true

    /** Must match the Gradle plugin's `getCompilerPluginId()`. */
    override val pluginId: String = PLUGIN_ID

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        // `IrGenerationExtension.registerExtension` (a companion-object function, called via
        // the ExtensionStorage receiver) is how any number of IR extensions get registered —
        // we only need the one. `configuration` would carry any -P plugin:...=... options a
        // consumer passed in; we don't accept any today (see FieldValidatorGradlePlugin's
        // applyToCompilation, which always returns an empty option list).
        IrGenerationExtension.registerExtension(
            ValidatedIrGenerationExtension(
                configuration.get(DUMP_DIR_KEY),
                collectAll = configuration.get(COLLECT_ALL_KEY) ?: false,
                testsDirectory = configuration.get(TESTS_DIR_KEY),
            ),
        )
        // Same idea, for the FIR side: registers our checkers extension so the frontend
        // actually consults it while type-checking every file in the compilation.
        FirExtensionRegistrarAdapter.registerExtension(
            ValidatedFirExtensionRegistrar(requireMessages = configuration.get(REQUIRE_MESSAGES_KEY) ?: false),
        )
    }
}
