package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.project.Project
import org.jetbrains.kotlin.idea.fir.extensions.KotlinBundledFirCompilerPluginProvider
import java.nio.file.Path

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
        if (!IdeFirJars.isFieldValidatorCompilerPlugin(userSuppliedPluginJar)) return null
        val pluginDirectory = PluginManagerCore.getPlugin(PluginId.getId(PLUGIN_ID))?.pluginPath ?: return null
        return IdeFirJars.bundledJar(pluginDirectory, IdeFirJars.ideKotlinVersion())
    }

    companion object {
        const val PLUGIN_ID = "io.github.abdullahkhan118.fieldvalidator.intellij"
    }
}
