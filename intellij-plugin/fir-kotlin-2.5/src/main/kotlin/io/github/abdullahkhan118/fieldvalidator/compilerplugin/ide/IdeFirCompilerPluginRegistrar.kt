package io.github.abdullahkhan118.fieldvalidator.compilerplugin.ide

import io.github.abdullahkhan118.fieldvalidator.compilerplugin.PLUGIN_ID
import io.github.abdullahkhan118.fieldvalidator.compilerplugin.REQUIRE_MESSAGES_KEY
import io.github.abdullahkhan118.fieldvalidator.compilerplugin.ValidatedFirExtensionRegistrar
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrarAdapter

/**
 * The editor's entry point: registers only the FIR extensions (declared `validate()` members and the
 * constraint compile errors). The editor never runs IR, so the IR extension is not part of this jar.
 */
@OptIn(ExperimentalCompilerApi::class)
class IdeFirCompilerPluginRegistrar : CompilerPluginRegistrar() {
    override val supportsK2: Boolean = true
    override val pluginId: String = PLUGIN_ID

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        // The editor passes the module's compiler-plugin options too, so it reports the same errors as the build.
        FirExtensionRegistrarAdapter.registerExtension(
            ValidatedFirExtensionRegistrar(requireMessages = configuration.get(REQUIRE_MESSAGES_KEY) ?: false),
        )
    }
}
