// Included build of the root project, see ../settings.gradle.kts.
dependencyResolutionManagement {
    repositories { mavenCentral() }
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}
rootProject.name = "compiler-plugin"

// The same plugin built against an older Kotlin line (published as compiler-plugin-kotlin-<version>).
include(":compiler-plugin-kotlin-2.4")
project(":compiler-plugin-kotlin-2.4").projectDir = file("kotlin-2.4")
