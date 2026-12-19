import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * Kotlin Multiplatform consumer of field-validator (JVM, JS, Wasm, Native). The common tests run on every target the
 * host can execute (on a Mac: JVM, JS, Wasm on Node, macOS and the iOS simulator):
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
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { nodejs() }
    // wasmWasi is published by the libraries; testing it needs wasmtime, which this sample does not set up.
    macosArm64()
    iosArm64()
    iosSimulatorArm64()
    linuxX64()
    linuxArm64()
    mingwX64()
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
