import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.buildconfig)
    `java-gradle-plugin`
    `maven-publish`
}

group = "io.github.abdullahkhan118.fieldvalidator"
version = libs.versions.fieldvalidator.get()

dependencies {
    // Only the types needed to describe "add this compiler plugin to kotlinc's classpath".
    // This module does NOT depend on :compiler-plugin, it only needs its Maven coordinates.
    compileOnly(libs.kotlin.gradle.plugin.api)
}

kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

// Generates `BuildConfig` so the plugin never hardcodes its own coordinates.
buildConfig {
    packageName("io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle")
    buildConfigField("GROUP", project.group.toString())
    buildConfigField("COMPILER_PLUGIN_ARTIFACT", "compiler-plugin")
    buildConfigField("VERSION", project.version.toString())
    buildConfigField("KOTLIN_VERSION", libs.versions.kotlin.get())
    buildConfigField("ANNOTATIONS_ARTIFACT", "annotations")
    buildConfigField("RUNTIME_ARTIFACT", "runtime")
}

gradlePlugin {
    plugins {
        create("fieldValidatorPlugin") {
            id = "io.github.abdullahkhan118.fieldvalidator"
            implementationClass =
                "io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle.FieldValidatorGradlePlugin"
        }
    }
}
