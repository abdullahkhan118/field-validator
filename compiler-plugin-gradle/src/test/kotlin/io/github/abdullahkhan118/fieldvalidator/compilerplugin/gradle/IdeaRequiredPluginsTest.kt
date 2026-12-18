package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** How the Gradle plugin edits IntelliJ's `.idea/externalDependencies.xml` (the "Required Plugins" setting). */
class IdeaRequiredPluginsTest {

    private val id = "io.github.abdullahkhan118.fieldvalidator.intellij"

    @Test
    fun `creates the file when there is none`() {
        val created = IdeaRequiredPlugins.merge(null, id)!!
        assertEquals(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <project version="4">
              <component name="ExternalDependencies">
                <plugin id="$id" />
              </component>
            </project>

            """.trimIndent(),
            created,
        )
    }

    @Test
    fun `adds the plugin next to plugins the project already requires`() {
        val existing = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project version="4">
              <component name="ExternalDependencies">
                <plugin id="org.jetbrains.kotlin" />
              </component>
            </project>
        """.trimIndent()
        val merged = IdeaRequiredPlugins.merge(existing, id)!!
        assertTrue(merged.contains("<plugin id=\"org.jetbrains.kotlin\" />"), merged)
        assertTrue(merged.contains("<plugin id=\"$id\" />"), merged)
        assertEquals(1, Regex("ExternalDependencies").findAll(merged).count(), "must not add a second component:\n$merged")
    }

    @Test
    fun `fills an empty component`() {
        val existing = "<project version=\"4\">\n  <component name=\"ExternalDependencies\" />\n</project>\n"
        val merged = IdeaRequiredPlugins.merge(existing, id)!!
        assertTrue(merged.contains("<component name=\"ExternalDependencies\">\n    <plugin id=\"$id\" />\n  </component>"), merged)
    }

    @Test
    fun `adds the component to a file that has other components`() {
        val existing = "<project version=\"4\">\n  <component name=\"Other\" />\n</project>\n"
        val merged = IdeaRequiredPlugins.merge(existing, id)!!
        assertTrue(merged.contains("<component name=\"Other\" />"), merged)
        assertTrue(merged.contains("<component name=\"ExternalDependencies\">\n    <plugin id=\"$id\" />"), merged)
        assertTrue(merged.trimEnd().endsWith("</project>"), merged)
    }

    @Test
    fun `leaves the file alone when the plugin is already required`() {
        val existing = "<project version=\"4\">\n  <component name=\"ExternalDependencies\">\n    <plugin id=\"$id\" min-version=\"1.0\" />\n  </component>\n</project>\n"
        assertNull(IdeaRequiredPlugins.merge(existing, id))
    }

    @Test
    fun `never rewrites a file it does not understand`() {
        assertNull(IdeaRequiredPlugins.merge("not xml at all", id))
    }

    @Test
    fun `running twice changes nothing the second time`() {
        val once = IdeaRequiredPlugins.merge(null, id)!!
        assertNull(IdeaRequiredPlugins.merge(once, id))
    }
}
