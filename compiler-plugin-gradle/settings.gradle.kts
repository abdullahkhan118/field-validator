// Included build of the root project, see ../settings.gradle.kts.
dependencyResolutionManagement {
    repositories { mavenCentral() }
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}
rootProject.name = "compiler-plugin-gradle"
