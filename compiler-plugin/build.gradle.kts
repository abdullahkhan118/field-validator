import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    `maven-publish`
}

group = "io.github.abdullahkhan118.fieldvalidator"
version = libs.versions.fieldvalidator.get()

dependencies {
    // Provided by kotlinc itself at compile time; must NOT be bundled into our jar.
    compileOnly(libs.kotlin.compiler.embeddable)
}

kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
