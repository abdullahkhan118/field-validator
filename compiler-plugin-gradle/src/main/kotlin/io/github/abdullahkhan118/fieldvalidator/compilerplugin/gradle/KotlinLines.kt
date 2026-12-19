package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

/**
 * The Kotlin lines (major.minor) field-validator's compiler plugin is built for, and the artifact for each: the
 * current line uses `compiler-plugin`, older ones `compiler-plugin-kotlin-<major.minor>`.
 */
internal object KotlinLines {
    private val current = majorMinor(BuildConfig.KOTLIN_VERSION)
    private val older = BuildConfig.OLDER_KOTLIN_LINES.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    val supported: List<String> = listOf(current) + older

    /** The compiler-plugin artifact for Kotlin [version], or `null` if that line is not supported. */
    fun artifactFor(version: String): String? = when (majorMinor(version)) {
        current -> BuildConfig.COMPILER_PLUGIN_ARTIFACT
        in older -> "${BuildConfig.COMPILER_PLUGIN_ARTIFACT}-kotlin-${majorMinor(version)}"
        else -> null
    }

    private fun majorMinor(version: String): String = version.split('.').take(2).joinToString(".")
}
