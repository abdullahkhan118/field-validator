plugins {
    base
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

val fieldValidatorVersion = libs.versions.fieldvalidator.get()

allprojects {
    group = "io.github.abdullahkhan118.fieldvalidator"
    version = fieldValidatorVersion
}

// `./gradlew build` should also build the two included builds.
tasks.named("build") {
    dependsOn(gradle.includedBuild("compiler-plugin").task(":build"))
    dependsOn(gradle.includedBuild("compiler-plugin-gradle").task(":build"))
}
