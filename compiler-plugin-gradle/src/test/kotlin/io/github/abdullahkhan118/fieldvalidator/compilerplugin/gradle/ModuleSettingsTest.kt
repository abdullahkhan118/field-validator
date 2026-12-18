package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

import org.gradle.api.Project
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * `requireMessages` can be set for all modules (root property), for one module (its own property) or in one
 * module's `fieldValidator { }` block, which always wins.
 */
class ModuleSettingsTest {

    @TempDir
    lateinit var dir: File

    private fun build(rootProperty: String? = null): Pair<Project, Project> {
        val root = ProjectBuilder.builder().withProjectDir(File(dir, "root")).build()
        rootProperty?.let { root.extensions.extraProperties.set(FieldValidatorExtension.REQUIRE_MESSAGES_PROPERTY, it) }
        val api = ProjectBuilder.builder().withName("api").withParent(root).build()
        val internal = ProjectBuilder.builder().withName("internal").withParent(root).build()
        listOf(api, internal).forEach { it.pluginManager.apply(FieldValidatorGradlePlugin::class.java) }
        return api to internal
    }

    private val Project.requireMessages: Boolean
        get() = extensions.getByType(FieldValidatorExtension::class.java).requireMessages.get()

    @Test
    fun `off by default`() {
        val (api, internal) = build()
        assertEquals(false, api.requireMessages)
        assertEquals(false, internal.requireMessages)
    }

    @Test
    fun `the root property applies to all modules`() {
        val (api, internal) = build(rootProperty = "true")
        assertEquals(true, api.requireMessages)
        assertEquals(true, internal.requireMessages)
    }

    @Test
    fun `a module property applies to that module only`() {
        val (api, internal) = build()
        api.extensions.extraProperties.set(FieldValidatorExtension.REQUIRE_MESSAGES_PROPERTY, "true")
        assertEquals(true, api.requireMessages)
        assertEquals(false, internal.requireMessages)
    }

    @Test
    fun `the module's fieldValidator block wins over the properties`() {
        val (api, internal) = build(rootProperty = "true")
        internal.extensions.getByType(FieldValidatorExtension::class.java).requireMessages.set(false)
        assertEquals(true, api.requireMessages)
        assertEquals(false, internal.requireMessages)
    }

    @Test
    fun `collectAllViolations follows the same rules`() {
        val (api, internal) = build()
        assertEquals(false, api.extensions.getByType(FieldValidatorExtension::class.java).collectAllViolations.get())
        api.extensions.extraProperties.set(FieldValidatorExtension.COLLECT_ALL_PROPERTY, "true")
        assertEquals(true, api.extensions.getByType(FieldValidatorExtension::class.java).collectAllViolations.get())
        assertEquals(false, internal.extensions.getByType(FieldValidatorExtension::class.java).collectAllViolations.get())
    }
}
