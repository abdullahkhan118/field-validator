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

internal const val TESTS_DIR_OPTION = "testsDir"

internal val TESTS_DIR_KEY: CompilerConfigurationKey<String> = CompilerConfigurationKey.create("field-validator generated tests directory")

internal const val COLLECT_ALL_OPTION = "collectAllViolations"

internal val COLLECT_ALL_KEY: CompilerConfigurationKey<Boolean> =
    CompilerConfigurationKey.create("field-validator: report every violation instead of the first")

internal const val REQUIRE_MESSAGES_OPTION = "requireMessages"

internal val REQUIRE_MESSAGES_KEY: CompilerConfigurationKey<Boolean> =
    CompilerConfigurationKey.create("field-validator: every constraint needs a message")

/**
 * Reads the plugin's command-line options (`-P plugin:<id>:dumpDir=<path>`). The Gradle plugin passes
 * `dumpDir` unless `fieldvalidator.dumpGeneratedCode=false`, and `requireMessages=true` when the module requires a
 * `message` on every constraint (`fieldvalidator.requireMessages` / `fieldValidator { requireMessages }`).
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
        CliOption(
            optionName = TESTS_DIR_OPTION,
            valueDescription = "<path>",
            description = "Directory to write generated boundary tests (kotlin.test) for the constrained classes.",
            required = false,
        ),
        CliOption(
            optionName = COLLECT_ALL_OPTION,
            valueDescription = "true|false",
            description = "Run every check of an object or call and throw all violations together.",
            required = false,
        ),
        CliOption(
            optionName = REQUIRE_MESSAGES_OPTION,
            valueDescription = "true|false",
            description = "Report a compile error for every constraint annotation without a message.",
            required = false,
        ),
    )

    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) {
        when (option.optionName) {
            DUMP_DIR_OPTION -> configuration.put(DUMP_DIR_KEY, value)
            TESTS_DIR_OPTION -> configuration.put(TESTS_DIR_KEY, value)
            COLLECT_ALL_OPTION -> configuration.put(COLLECT_ALL_KEY, value.toBoolean())
            REQUIRE_MESSAGES_OPTION -> configuration.put(REQUIRE_MESSAGES_KEY, value.toBoolean())
            else -> error("Unknown field-validator option: ${option.optionName}")
        }
    }
}
