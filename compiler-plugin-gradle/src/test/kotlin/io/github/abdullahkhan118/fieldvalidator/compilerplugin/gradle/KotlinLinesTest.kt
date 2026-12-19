package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class KotlinLinesTest {
    @Test
    fun `each supported Kotlin line gets its compiler-plugin artifact`() {
        assertEquals("compiler-plugin", KotlinLines.artifactFor(BuildConfig.KOTLIN_VERSION))
        assertEquals("compiler-plugin-kotlin-2.4", KotlinLines.artifactFor("2.4.10"))
        assertEquals("compiler-plugin-kotlin-2.4", KotlinLines.artifactFor("2.4.0-RC"))
        assertNull(KotlinLines.artifactFor("2.3.21"))
        assertEquals(listOf("2.5", "2.4"), KotlinLines.supported)
    }
}
