package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import java.io.File
import org.jetbrains.kotlin.gradle.dsl.KotlinTopLevelExtensionConfig
import org.jetbrains.kotlin.gradle.plugin.FilesOptionKind
import org.jetbrains.kotlin.gradle.plugin.FilesSubpluginOption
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

    /** The compiler-plugin artifact for this project's Kotlin line (set once the Kotlin version is known). */
    private var compilerPluginArtifact: String = BuildConfig.COMPILER_PLUGIN_ARTIFACT

    override fun apply(target: Project) {
        target.extensions.create(FieldValidatorExtension.NAME, FieldValidatorExtension::class.java).apply {
            // findProperty sees -P, the root gradle.properties and the module's own gradle.properties.
            fun flag(name: String) = target.provider { target.findProperty(name)?.toString()?.toBoolean() ?: false }
            requireMessages.convention(flag(FieldValidatorExtension.REQUIRE_MESSAGES_PROPERTY))
            collectAllViolations.convention(flag(FieldValidatorExtension.COLLECT_ALL_PROPERTY))
            generateTests.convention(flag(FieldValidatorExtension.GENERATE_TESTS_PROPERTY))
        }
        target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            target.afterEvaluate {
                val settings = target.extensions.getByType(FieldValidatorExtension::class.java)
                if (settings.generateTests.get()) target.dependencies.add("testImplementation", "org.jetbrains.kotlin:kotlin-test")
            }
        }
        requireIntellijPlugin(target)
        // Kotlin/JVM: the libraries go to `implementation`; Kotlin Multiplatform: to `commonMainImplementation`.
        mapOf(JVM_PLUGIN to "implementation", MULTIPLATFORM_PLUGIN to "commonMainImplementation").forEach { (plugin, configuration) ->
            target.pluginManager.withPlugin(plugin) {
                verifyKotlinVersion(target)
                target.dependencies.add(configuration, "${BuildConfig.GROUP}:${BuildConfig.ANNOTATIONS_ARTIFACT}:${BuildConfig.VERSION}")
                target.dependencies.add(configuration, "${BuildConfig.GROUP}:${BuildConfig.RUNTIME_ARTIFACT}:${BuildConfig.VERSION}")
            }
        }
        target.afterEvaluate {
            if (!target.pluginManager.hasPlugin(JVM_PLUGIN) && !target.pluginManager.hasPlugin(MULTIPLATFORM_PLUGIN)) {
                throw GradleException(
                    "field-validator supports Kotlin/JVM and Kotlin Multiplatform (JVM, JS) projects: apply " +
                        "`$JVM_PLUGIN` or `$MULTIPLATFORM_PLUGIN` (Android is not supported in ${BuildConfig.VERSION}).",
                )
            }
        }
    }

    /**
     * Lists the field-validator IntelliJ plugin as a required plugin of the IntelliJ project, so IntelliJ offers to
     * install it. The task runs during IntelliJ's Gradle sync: it hangs below `prepareKotlinIdeaImport`, the umbrella
     * task IntelliJ runs before importing (registered here if the Kotlin Gradle plugin has not done so, exactly the
     * way it does itself). Turn it off with `fieldvalidator.intellijRequiredPlugin=false`.
     */
    private fun requireIntellijPlugin(project: Project) {
        // The umbrella always exists, whatever the setting, so the set of tasks does not depend on it.
        val umbrella = if (IDEA_IMPORT_TASK in project.tasks.names) {
            project.tasks.named(IDEA_IMPORT_TASK)
        } else {
            project.tasks.register(IDEA_IMPORT_TASK) { it.description = "Umbrella for all tasks required to run before IDEA/Gradle import" }
        }
        val enabled = project.providers.gradleProperty(RequireIntellijPluginTask.PROPERTY).map { it.toBoolean() }.orElse(true)
        if (!enabled.get()) return
        val require = project.tasks.register("fieldValidatorRequireIntellijPlugin", RequireIntellijPluginTask::class.java) { task ->
            task.pluginId.set(BuildConfig.INTELLIJ_PLUGIN_ID)
            task.ideaDirectory.set(project.rootProject.layout.projectDirectory.dir(".idea"))
        }
        umbrella.configure { it.dependsOn(require) }
    }

    /** Every compilation (main and test alike) gets the plugin. */
    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean = true

    /**
     * Passes `dumpDir` so the compiler plugin writes a readable listing of the generated code to
     * `build/generated/field-validator/<compilation>/` (like KSP's `build/generated/ksp/`). It is on by default; set `fieldvalidator.dumpGeneratedCode=false`
     * (in `gradle.properties` or with `-P`) to turn it off. The directory is an output of the compile task.
     */
    override fun applyToCompilation(kotlinCompilation: KotlinCompilation<*>): Provider<List<SubpluginOption>> {
        val project = kotlinCompilation.target.project
        verifyKotlinVersion(project)
        val enabled = project.providers.gradleProperty(DUMP_PROPERTY).map { it.toBoolean() }.orElse(true)
        // Multiplatform targets each get their own folder (jvmMain, jsMain, ...), JVM projects keep main / test.
        val multiplatform = project.pluginManager.hasPlugin(MULTIPLATFORM_PLUGIN)
        val folder = if (multiplatform) kotlinCompilation.target.targetName + kotlinCompilation.name.replaceFirstChar { it.uppercase() } else kotlinCompilation.name
        val directory = project.layout.buildDirectory.dir("generated/field-validator/$folder")
        // The listing is a real output of the compile task, so it is restored from the build cache, recreated
        // when deleted, and rewritten when the property is toggled.
        kotlinCompilation.compileTaskProvider.configure { task ->
            task.outputs.dir(directory)
            task.inputs.property(DUMP_PROPERTY, enabled)
            // Point people at the generated code once per real compilation (not on up-to-date builds).
            val projectDirectory = project.projectDir
            task.doLast { compileTask ->
                val root = directory.get().asFile
                val views = File(root, "kotlin").walkTopDown().count { it.isFile && it.extension == "kt" }
                if (enabled.get() && views > 0) {
                    compileTask.logger.lifecycle(
                        "field-validator: view the generated code in ${root.relativeToOrSelf(projectDirectory)}/kotlin " +
                            "($views file(s); disable with -P$DUMP_PROPERTY=false)",
                    )
                }
            }
        }
        val settings = project.extensions.getByType(FieldValidatorExtension::class.java)
        val testsDirectory = project.layout.buildDirectory.dir("generated/field-validator/tests")
        // Generated tests: Kotlin/JVM projects only for now.
        if (!multiplatform) when (kotlinCompilation.name) {
            // Main writes the tests; test compiles and runs them.
            "main" -> kotlinCompilation.compileTaskProvider.configure { task ->
                task.outputs.dir(testsDirectory).optional()
                task.inputs.property(FieldValidatorExtension.GENERATE_TESTS_PROPERTY, settings.generateTests)
                // Not cleared per compilation: incremental builds only revisit changed classes (`clean` drops stale tests).
            }
            "test" -> {
                kotlinCompilation.defaultSourceSet.kotlin.srcDir(testsDirectory)
                kotlinCompilation.compileTaskProvider.configure { task ->
                    task.dependsOn(project.tasks.named(kotlinCompilation.target.compilations.getByName("main").compileKotlinTaskName))
                }
            }
        }
        return project.provider {
            buildList {
                if (enabled.get()) add(FilesSubpluginOption("dumpDir", listOf(directory.get().asFile), FilesOptionKind.INTERNAL))
                if (settings.requireMessages.get()) add(SubpluginOption("requireMessages", "true"))
                if (settings.collectAllViolations.get()) add(SubpluginOption("collectAllViolations", "true"))
                if (!multiplatform && kotlinCompilation.name == "main" && settings.generateTests.get()) {
                    add(FilesSubpluginOption("testsDir", listOf(testsDirectory.get().asFile), FilesOptionKind.INTERNAL))
                }
            }
        }
    }

    /** Key for the compiler plugin's command-line options; must match the registrar's id. */
    override fun getCompilerPluginId(): String = "io.github.abdullahkhan118.fieldvalidator.compilerplugin"

    override fun getPluginArtifact(): SubpluginArtifact = SubpluginArtifact(
        groupId = BuildConfig.GROUP,
        artifactId = compilerPluginArtifact,
        version = BuildConfig.VERSION,
    )

    private fun verifyKotlinVersion(project: Project) {
        val actual = (project.extensions.findByName("kotlin") as? KotlinTopLevelExtensionConfig)
            ?.coreLibrariesVersion
            ?: return
        compilerPluginArtifact = KotlinLines.artifactFor(actual) ?: throw GradleException(
            "field-validator ${BuildConfig.VERSION} supports Kotlin ${KotlinLines.supported.joinToString(", ") { "$it.x" }} " +
                "but this project uses Kotlin $actual. Compiler plugins only work with the Kotlin version " +
                "they were built against: use one of those or a matching field-validator release.",
        )
    }

    private companion object {
        /** Gradle property that turns the generated-code listing off when set to `false`. */
        const val DUMP_PROPERTY = "fieldvalidator.dumpGeneratedCode"

        const val JVM_PLUGIN = "org.jetbrains.kotlin.jvm"
        const val MULTIPLATFORM_PLUGIN = "org.jetbrains.kotlin.multiplatform"

        /** The Kotlin Gradle plugin's task that IntelliJ runs before a Gradle import. */
        const val IDEA_IMPORT_TASK = "prepareKotlinIdeaImport"
    }
}
