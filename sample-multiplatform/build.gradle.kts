import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * Kotlin Multiplatform consumer of field-validator (JVM and JS on Node). The common tests run on both targets:
 * ./gradlew :sample-multiplatform:allTests
 */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    id("io.github.abdullahkhan118.fieldvalidator")
}

// The plugin adds annotations/runtime by Maven coordinates; map them to this build's projects.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("${project.group}:annotations:${project.version}")).using(project(":annotations"))
        substitute(module("${project.group}:runtime:${project.version}")).using(project(":runtime"))
    }
}

kotlin {
    jvmToolchain(21)
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    js { nodejs() }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
