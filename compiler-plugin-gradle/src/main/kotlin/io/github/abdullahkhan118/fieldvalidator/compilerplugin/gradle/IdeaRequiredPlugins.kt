package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

/**
 * Adds a plugin to IntelliJ's "Required Plugins" list, stored in `.idea/externalDependencies.xml`. When someone
 * opens the project and that plugin is missing, IntelliJ shows a notification offering to install it.
 *
 * The file is only changed by adding one `<plugin id="..."/>` entry; everything else in it is left as it is.
 */
internal object IdeaRequiredPlugins {
    const val FILE_NAME = "externalDependencies.xml"

    /**
     * Returns the new content of `externalDependencies.xml` with [pluginId] required, or `null` when nothing has to
     * change (already listed, or a file in a format we do not recognise, which we never overwrite).
     */
    fun merge(existing: String?, pluginId: String): String? {
        val entry = "<plugin id=\"$pluginId\" />"
        if (existing.isNullOrBlank()) {
            return """
                |<?xml version="1.0" encoding="UTF-8"?>
                |<project version="4">
                |  <component name="ExternalDependencies">
                |    $entry
                |  </component>
                |</project>
                |""".trimMargin()
        }
        if (Regex("""<plugin\s+id\s*=\s*"${Regex.escape(pluginId)}"""").containsMatchIn(existing)) return null

        val emptyComponent = Regex("""<component\s+name\s*=\s*"ExternalDependencies"\s*/>""")
        emptyComponent.find(existing)?.let { match ->
            return existing.replaceRange(
                match.range,
                "<component name=\"ExternalDependencies\">\n    $entry\n  </component>",
            )
        }
        val openComponent = Regex("""<component\s+name\s*=\s*"ExternalDependencies"\s*>""")
        openComponent.find(existing)?.let { match ->
            val insertAt = match.range.last + 1
            return existing.substring(0, insertAt) + "\n    $entry" + existing.substring(insertAt)
        }
        val projectEnd = existing.lastIndexOf("</project>")
        if (projectEnd < 0) return null
        return existing.substring(0, projectEnd) +
            "  <component name=\"ExternalDependencies\">\n    $entry\n  </component>\n" +
            existing.substring(projectEnd)
    }
}
