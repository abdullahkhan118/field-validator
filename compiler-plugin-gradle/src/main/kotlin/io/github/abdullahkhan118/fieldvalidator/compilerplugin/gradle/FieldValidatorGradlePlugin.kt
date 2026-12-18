package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.dsl.KotlinTopLevelExtensionConfig
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption

/**
 * Gradle entry point of field-validator: `plugins { id("io.github.abdullahkhan118.fieldvalidator") }`.
 *
 * Applying it
 * 1. verifies the consumer's Kotlin version is one this plugin was built against (compiler
 *    plugins use internal compiler APIs and only work with a matching Kotlin version),
 * 2. adds the `annotations` and `runtime` artifacts to the `implementation` configuration,
 * 3. puts the compiler plugin (FIR checks + IR constructor checks) on kotlinc's plugin classpath
 *    for every compilation of the module.
 *
 * This class contains no validation logic, it only describes the plugin to the Kotlin Gradle
 * plugin. JVM-only in v0.1.0 (`org.jetbrains.kotlin.jvm`).
 */
abstract class FieldValidatorGradlePlugin : KotlinCompilerPluginSupportPlugin {

    override fun apply(target: Project) {
        target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            verifyKotlinVersion(target)
            target.dependencies.add("implementation", "${BuildConfig.GROUP}:${BuildConfig.ANNOTATIONS_ARTIFACT}:${BuildConfig.VERSION}")
            target.dependencies.add("implementation", "${BuildConfig.GROUP}:${BuildConfig.RUNTIME_ARTIFACT}:${BuildConfig.VERSION}")
        }
        if (!target.pluginManager.hasPlugin("org.jetbrains.kotlin.jvm")) {
            target.afterEvaluate {
                if (!target.pluginManager.hasPlugin("org.jetbrains.kotlin.jvm")) {
                    throw GradleException(
                        "field-validator supports only Kotlin/JVM projects: apply `org.jetbrains.kotlin.jvm` " +
                            "(Kotlin Multiplatform and Android are not supported in ${BuildConfig.VERSION}).",
                    )
                }
            }
        }
    }

    /** Every compilation (main and test alike) gets the plugin. */
    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean = true

    /** No options are passed to the compiler plugin yet. */
    override fun applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> {
        val project = kotlinCompilation.target.project
        verifyKotlinVersion(project)
        return project.provider { emptyList() }
    }

    /** Key for the compiler plugin's command-line options; must match the registrar's id. */
    override fun getCompilerPluginId(): String = "io.github.abdullahkhan118.fieldvalidator.compilerplugin"

    override fun getPluginArtifact(): SubpluginArtifact = SubpluginArtifact(
        groupId = BuildConfig.GROUP,
        artifactId = BuildConfig.COMPILER_PLUGIN_ARTIFACT,
        version = BuildConfig.VERSION,
    )

    private fun verifyKotlinVersion(project: Project) {
        val actual = (project.extensions.findByName("kotlin") as? KotlinTopLevelExtensionConfig)
            ?.coreLibrariesVersion
            ?: return
        if (majorMinor(actual) != majorMinor(BuildConfig.KOTLIN_VERSION)) {
            throw GradleException(
                "field-validator ${BuildConfig.VERSION} was built for Kotlin ${majorMinor(BuildConfig.KOTLIN_VERSION)}.x " +
                    "but this project uses Kotlin $actual. Compiler plugins only work with the Kotlin version " +
                    "they were built against: use Kotlin ${BuildConfig.KOTLIN_VERSION} or a matching field-validator release.",
            )
        }
    }

    private fun majorMinor(version: String): String = version.split('.').take(2).joinToString(".")
}
