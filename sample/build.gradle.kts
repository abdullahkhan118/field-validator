import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    // Applies the compiler plugin and adds :annotations + :runtime. Resolved from the included
    // build (see settings.gradle.kts), no mavenLocal needed.
    id("io.github.abdullahkhan118.fieldvalidator")
    application
}

// The plugin adds annotations/runtime by Maven coordinates; map them to this build's projects.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("${project.group}:annotations:${project.version}")).using(project(":annotations"))
        substitute(module("${project.group}:runtime:${project.version}")).using(project(":runtime"))
    }
}

dependencies {
    ksp(project(":processor"))
    kspTest(project(":processor"))
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("io.github.abdullahkhan118.fieldvalidator.sample.MainKt")
}

kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

tasks.test {
    useJUnitPlatform()
}
