package io.github.abdullahkhan118.fieldvalidator.sample

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** End to end through the real Gradle plugin: the KSP-style generated views are written by default. */
class GeneratedCodeDumpTest {

    private val root = File("build/generated/field-validator/main")
    private val views = File(root, "kotlin/io/github/abdullahkhan118/fieldvalidator/sample")

    @Test
    fun `the Gradle plugin writes a readable view of the generated code by default`() {
        val user = File(views, "User.kt")
        assertTrue(user.exists(), "expected ${user.absolutePath}; disable with -Pfieldvalidator.dumpGeneratedCode=false")
        val text = user.readText()
        assertTrue(text.contains("[FIR] declared: private fun validate(): Unit"), text)
        assertTrue(text.contains("init {\n        validate()"), "the init block must call the method:\n$text")
        assertTrue(text.contains("checkRange(") && text.contains("checkEmail("), text)
        assertTrue(text.contains("kotlinx.serialization decoding constructor"), text)
    }

    @Test
    fun `body properties, setters and secondary constructors are visible for Settings`() {
        val text = File(views, "Settings.kt").readText()
        assertTrue(text.contains("[FIR] declared: private fun validateBody(): Unit"), text)
        assertTrue(text.contains("var retries: Int\n        set(value) {"), text)
        assertTrue(text.contains("init {\n        validate()\n    }"), text)
        assertTrue(text.contains("init {\n        validateBody()\n    }"), text)
    }

    @Test
    fun `the raw compiler dump is written too`() {
        assertTrue(File(root, "ir/io.github.abdullahkhan118.fieldvalidator.sample.User.ir.txt").exists())
    }
}
