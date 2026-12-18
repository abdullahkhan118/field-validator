package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey

/** Must match the Gradle plugin's `getCompilerPluginId()`. */
internal const val PLUGIN_ID = "io.github.abdullahkhan118.fieldvalidator.compilerplugin"

internal const val DUMP_DIR_OPTION = "dumpDir"

internal val DUMP_DIR_KEY: CompilerConfigurationKey<String> = CompilerConfigurationKey.create("field-validator dump directory")

/**
 * Reads the plugin's command-line options (`-P plugin:<id>:dumpDir=<path>`). The Gradle plugin passes
 * `dumpDir` unless `fieldvalidator.dumpGeneratedCode=false`.
 */
@OptIn(ExperimentalCompilerApi::class)
class ValidatedCommandLineProcessor : CommandLineProcessor {
    override val pluginId: String = PLUGIN_ID

    override val pluginOptions: Collection<AbstractCliOption> = listOf(
        CliOption(
            optionName = DUMP_DIR_OPTION,
            valueDescription = "<path>",
            description = "Directory to write a readable Kotlin-like listing of the code generated for each constrained class.",
            required = false,
        ),
    )

    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) {
        when (option.optionName) {
            DUMP_DIR_OPTION -> configuration.put(DUMP_DIR_KEY, value)
            else -> error("Unknown field-validator option: ${option.optionName}")
        }
    }
}
