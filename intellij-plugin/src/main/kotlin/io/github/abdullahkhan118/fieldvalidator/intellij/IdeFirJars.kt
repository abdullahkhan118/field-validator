package io.github.abdullahkhan118.fieldvalidator.intellij

import org.jetbrains.kotlin.config.KotlinCompilerVersion
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/** Finds field-validator's compiler plugin among a project's compiler plugins, and the matching IDE jar. */
object IdeFirJars {
    /** Every build of field-validator's compiler plugin contains this class. */
    const val REGISTRAR_CLASS = "io/github/abdullahkhan118/fieldvalidator/compilerplugin/ValidatedCompilerPluginRegistrar.class"

    /** Inside this plugin's directory: `fir/field-validator-fir-kotlin-<major.minor>.jar`. */
    const val FIR_DIRECTORY = "fir"

    private val checked = ConcurrentHashMap<Pair<Path, Long>, Boolean>()

    fun isFieldValidatorCompilerPlugin(path: Path): Boolean = when {
        Files.isDirectory(path) -> Files.isRegularFile(path.resolve(REGISTRAR_CLASS))
        Files.isRegularFile(path) -> checked.getOrPut(path to Files.getLastModifiedTime(path).toMillis()) {
            runCatching { ZipFile(path.toFile()).use { it.getEntry(REGISTRAR_CLASS) != null } }.getOrDefault(false)
        }
        else -> false
    }

    /** The bundled FIR jar for [kotlinVersion] (only major.minor matters), or `null` if none is shipped for it. */
    fun bundledJar(pluginDirectory: Path, kotlinVersion: String): Path? {
        val majorMinor = majorMinor(kotlinVersion) ?: return null
        return pluginDirectory.resolve(FIR_DIRECTORY).resolve("field-validator-fir-kotlin-$majorMinor.jar").takeIf { Files.isRegularFile(it) }
    }

    fun majorMinor(version: String): String? =
        Regex("""^(\d+)\.(\d+)""").find(version)?.let { "${it.groupValues[1]}.${it.groupValues[2]}" }

    /** The Kotlin compiler embedded in the running IDE, e.g. `2.4.10-release-377`. */
    fun ideKotlinVersion(): String = KotlinCompilerVersion.VERSION
}
