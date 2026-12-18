// Standalone build for the IntelliJ plugin (not part of the root build, so a normal `./gradlew build`
// does not download an IDE). Run it with `./gradlew -p intellij-plugin build`.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}

rootProject.name = "intellij-plugin"

// The FIR part of the compiler plugin, built for the Kotlin compiler embedded in each IntelliJ line.
include(":fir-kotlin-2.4", ":fir-kotlin-2.5")
