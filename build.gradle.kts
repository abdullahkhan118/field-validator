plugins {
    base
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

val fieldValidatorVersion = libs.versions.fieldvalidator.get()

allprojects {
    group = "io.github.abdullahkhan118.fieldvalidator"
    version = fieldValidatorVersion
}

// `./gradlew build` should also build the two included builds.
tasks.named("build") {
    dependsOn(gradle.includedBuild("compiler-plugin").task(":build"))
    dependsOn(gradle.includedBuild("compiler-plugin").task(":compiler-plugin-kotlin-2.4:build"))
    dependsOn(gradle.includedBuild("compiler-plugin-gradle").task(":build"))
}

// The included builds are not part of the root task graph by default.
tasks.register("publishToMavenLocal") {
    group = "publishing"
    description = "Publishes every module, including the two included builds, to the local Maven repository."
    dependsOn(gradle.includedBuild("compiler-plugin").task(":publishToMavenLocal"))
    dependsOn(gradle.includedBuild("compiler-plugin").task(":compiler-plugin-kotlin-2.4:publishToMavenLocal"))
    dependsOn(gradle.includedBuild("compiler-plugin-gradle").task(":publishToMavenLocal"))
}

// Release helpers used by .github/workflows/release.yml (secrets come from the environment).
tasks.register("publishLibrariesToMavenCentral") {
    group = "publishing"
    description = "Publishes annotations, runtime and compiler-plugin to Maven Central (Central Portal)."
    dependsOn(":annotations:publishToMavenCentral", ":runtime:publishToMavenCentral")
    dependsOn(gradle.includedBuild("compiler-plugin").task(":publishToMavenCentral"))
    dependsOn(gradle.includedBuild("compiler-plugin").task(":compiler-plugin-kotlin-2.4:publishToMavenCentral"))
}

tasks.register("publishGradlePlugin") {
    group = "publishing"
    description = "Publishes the Gradle plugin to the Gradle Plugin Portal."
    dependsOn(gradle.includedBuild("compiler-plugin-gradle").task(":publishPlugins"))
}

tasks.register("publishToGitHubPackages") {
    group = "publishing"
    description = "Publishes every module, including the two included builds, to GitHub Packages."
    dependsOn(":annotations:publishAllPublicationsToGitHubPackagesRepository")
    dependsOn(":runtime:publishAllPublicationsToGitHubPackagesRepository")
    dependsOn(gradle.includedBuild("compiler-plugin").task(":publishAllPublicationsToGitHubPackagesRepository"))
    dependsOn(gradle.includedBuild("compiler-plugin").task(":compiler-plugin-kotlin-2.4:publishAllPublicationsToGitHubPackagesRepository"))
    dependsOn(gradle.includedBuild("compiler-plugin-gradle").task(":publishAllPublicationsToGitHubPackagesRepository"))
}
