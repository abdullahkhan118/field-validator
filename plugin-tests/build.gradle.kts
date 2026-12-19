import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    // Resolved to the :compiler-plugin included build by dependency substitution.
    testImplementation("${project.group}:compiler-plugin:${project.version}")
    testImplementation(project(":annotations"))
    testImplementation(project(":runtime"))
    testImplementation(libs.kctfork.core)
    testImplementation(libs.kotlin.compiler.embeddable)
    testImplementation(libs.kotlin.serialization.compiler.plugin)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit.jupiter)
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        optIn.add("org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi")
    }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

tasks.test {
    useJUnitPlatform()
    // Each test compiles Kotlin in-process; the default 512 MB heap can run out and write a .hprof dump.
    maxHeapSize = "1g"
}
