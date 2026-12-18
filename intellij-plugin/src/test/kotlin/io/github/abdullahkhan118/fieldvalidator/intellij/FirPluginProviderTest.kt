package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.jetbrains.kotlin.idea.fir.extensions.KotlinBundledFirCompilerPluginProvider
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry

class FirPluginProviderTest : BasePlatformTestCase() {

    private fun jarWith(vararg entries: String): Path {
        val jar = Files.createTempFile("compiler-plugin", ".jar")
        JarOutputStream(Files.newOutputStream(jar)).use { out ->
            entries.forEach { out.putNextEntry(ZipEntry(it)); out.write(byteArrayOf(0)); out.closeEntry() }
        }
        return jar
    }

    fun testProviderIsRegisteredWithTheKotlinPlugin() {
        val providers = ExtensionPointName.create<KotlinBundledFirCompilerPluginProvider>("org.jetbrains.kotlin.bundledFirCompilerPluginProvider")
        assertTrue(providers.extensionList.any { it is FieldValidatorFirPluginProvider })
    }

    fun testRecognisesFieldValidatorsCompilerPluginOnly() {
        assertTrue(IdeFirJars.isFieldValidatorCompilerPlugin(jarWith(IdeFirJars.REGISTRAR_CLASS)))
        assertFalse(IdeFirJars.isFieldValidatorCompilerPlugin(jarWith("org/example/OtherRegistrar.class")))
        assertFalse(IdeFirJars.isFieldValidatorCompilerPlugin(Path.of("/does/not/exist.jar")))
    }

    fun testOtherCompilerPluginsAreLeftToOtherProviders() {
        assertNull(FieldValidatorFirPluginProvider().provideBundledPluginJar(jarWith("org/example/OtherRegistrar.class")))
    }

    fun testPicksTheJarForTheIdesKotlinMajorMinor() {
        val pluginDirectory = Files.createTempDirectory("plugin")
        val fir = Files.createDirectories(pluginDirectory.resolve(IdeFirJars.FIR_DIRECTORY))
        val jar24 = Files.createFile(fir.resolve("field-validator-fir-kotlin-2.4.jar"))
        assertEquals(jar24, IdeFirJars.bundledJar(pluginDirectory, "2.4.10-release-377"))
        assertEquals(jar24, IdeFirJars.bundledJar(pluginDirectory, "2.4.21"))
        assertNull("no jar for 2.2 means the editor simply does not run the plugin", IdeFirJars.bundledJar(pluginDirectory, "2.2.20-release-333"))
        assertNull(IdeFirJars.bundledJar(pluginDirectory, "garbage"))
    }

    fun testIdeKotlinVersionIsReadable() {
        assertNotNull(IdeFirJars.majorMinor(IdeFirJars.ideKotlinVersion()))
    }
}
