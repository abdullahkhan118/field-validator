package io.github.abdullahkhan118.fieldvalidator.sample

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** End to end through the real Gradle plugin: the listing of generated code is written by default. */
class GeneratedCodeDumpTest {

    private val listing = File("build/field-validator/main/io.github.abdullahkhan118.fieldvalidator.sample.User.kt.txt")

    @Test
    fun `the Gradle plugin writes a readable listing of the generated code by default`() {
        assertTrue(listing.exists(), "expected ${listing.absolutePath}; disable with -Pfieldvalidator.dumpGeneratedCode=false")
        val text = listing.readText()
        assertTrue(text.contains("private fun \$validateConstructorProperties()"), text)
        assertTrue(text.contains("<this>.\$validateConstructorProperties()"), "the init block must call the method:\n$text")
        assertTrue(text.contains("checkRange(") && text.contains("checkEmail("), text)
    }
}
