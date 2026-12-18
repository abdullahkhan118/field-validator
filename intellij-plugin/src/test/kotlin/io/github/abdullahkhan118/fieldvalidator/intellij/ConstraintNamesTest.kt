package io.github.abdullahkhan118.fieldvalidator.intellij

import junit.framework.TestCase
import java.io.File

/** The plugin's copy of the constraint annotation names must match the annotations module. */
class ConstraintNamesTest : TestCase() {
    fun testListMatchesTheAnnotationsModule() {
        val dir = File(System.getProperty("fieldvalidator.annotationsDir"))
        assertTrue("missing $dir", dir.isDirectory)
        val declared = dir.walkTopDown().filter { it.extension == "kt" }
            .flatMap { Regex("""^annotation class (\w+)""", RegexOption.MULTILINE).findAll(it.readText()).map { m -> m.groupValues[1] } }
            .toSet()
        assertEquals(declared.sorted(), (GeneratedCode.CONSTRAINT_ANNOTATIONS + GeneratedCode.OTHER_ANNOTATIONS).sorted())
    }
}
