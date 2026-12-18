package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

/**
 * Lists the field-validator IntelliJ plugin as a required plugin of the IntelliJ project (`.idea/`), so IntelliJ
 * offers to install it with one click. Runs during IntelliJ's Gradle sync (it is wired before the Kotlin Gradle
 * plugin's `prepareKotlinIdeaImport` task) and does nothing for projects that are not opened in IntelliJ.
 */
@DisableCachingByDefault(because = "Edits a file in the IDE project directory")
abstract class RequireIntellijPluginTask : DefaultTask() {

    @get:Input
    abstract val pluginId: Property<String>

    /** The root project's `.idea` directory. */
    @get:Internal
    abstract val ideaDirectory: DirectoryProperty

    init {
        group = "ide"
        description = "Adds the field-validator IntelliJ plugin to IntelliJ's required plugins (.idea/externalDependencies.xml)."
        // Nothing to cache: it is a quick, idempotent edit that must see the current file.
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun require() {
        val directory = ideaDirectory.get().asFile
        if (!directory.isDirectory) return // not an IntelliJ project
        val file = File(directory, IdeaRequiredPlugins.FILE_NAME)
        // Several modules may apply the plugin and run this task in parallel: edit the file one at a time.
        synchronized(LOCK) {
            val updated = IdeaRequiredPlugins.merge(if (file.exists()) file.readText() else null, pluginId.get()) ?: return
            file.writeText(updated)
        }
        logger.lifecycle(
            "field-validator: listed the field-validator IntelliJ plugin in .idea/${IdeaRequiredPlugins.FILE_NAME}; " +
                "IntelliJ will offer to install it (disable with -P$PROPERTY=false)",
        )
    }

    companion object {
        /** Gradle property that turns this off when set to `false`. */
        const val PROPERTY = "fieldvalidator.intellijRequiredPlugin"
        private val LOCK = Any()
    }
}
