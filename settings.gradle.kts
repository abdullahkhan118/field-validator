pluginManagement {
    // The Gradle plugin is built from source, so a fresh clone needs no mavenLocal step.
    includeBuild("compiler-plugin-gradle")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

rootProject.name = "field-validator"

// The compiler plugin jar is resolved by the Gradle plugin through Maven coordinates; including
// the build lets Gradle substitute those coordinates with the local build.
includeBuild("compiler-plugin")

include(
    ":annotations",
    ":runtime",
    ":processor",
    ":detekt-rules",
    ":plugin-tests",
    ":sample",
)
