package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.project.Project
import org.jetbrains.kotlin.idea.fir.extensions.KotlinBundledFirCompilerPluginProvider
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * Makes the IntelliJ editor run field-validator's FIR extension, the way it runs kotlinx.serialization's:
 * when the editor finds field-validator's compiler plugin in a project's build, this provider hands it a FIR-only
 * jar bundled with this IntelliJ plugin, compiled for the Kotlin version embedded in the running IDE. The editor
 * then knows the generated `$validate...` members and reports the constraint compile errors while typing.
 *
 * IntelliJ asks every provider about every compiler-plugin jar of a project; this one answers only for
 * field-validator's, and only when it ships a jar for the IDE's Kotlin version (otherwise the editor simply does
 * not run the plugin, as before).
 */
class FieldValidatorFirPluginProvider : KotlinBundledFirCompilerPluginProvider {

    override fun provideBundledPluginJar(project: Project, userSuppliedPluginJar: Path): Path? =
        provideBundledPluginJar(userSuppliedPluginJar)

    override fun provideBundledPluginJar(userSuppliedPluginJar: Path): Path? {
        val ours = IdeFirJars.isFieldValidatorCompilerPlugin(userSuppliedPluginJar)
        if (!ours) {
            report(userSuppliedPluginJar, "not field-validator's compiler plugin, left to other providers")
            return null
        }
        val pluginDirectory = PluginManagerCore.getPlugin(PluginId.getId(PLUGIN_ID))?.pluginPath
        if (pluginDirectory == null) {
            report(userSuppliedPluginJar, "field-validator's compiler plugin, but this plugin's directory is unknown")
            return null
        }
        val kotlinVersion = IdeFirJars.ideKotlinVersion()
        val jar = IdeFirJars.bundledJar(pluginDirectory, kotlinVersion)
        report(
            userSuppliedPluginJar,
            if (jar != null) {
                "field-validator's compiler plugin: the editor gets $jar (IDE Kotlin $kotlinVersion)"
            } else {
                "field-validator's compiler plugin, but no FIR jar is bundled for IDE Kotlin $kotlinVersion " +
                    "(looked in ${pluginDirectory.resolve(IdeFirJars.FIR_DIRECTORY)})"
            },
        )
        return jar
    }

    /** One idea.log line per jar and outcome, so it is visible whether and how the editor asked. */
    private fun report(jar: Path, outcome: String) {
        if (reported.add("$jar|$outcome")) LOG.info("field-validator: asked about compiler plugin $jar -> $outcome")
    }

    companion object {
        const val PLUGIN_ID = "io.github.abdullahkhan118.fieldvalidator.intellij"
        private val LOG = Logger.getInstance(FieldValidatorFirPluginProvider::class.java)
        private val reported: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
