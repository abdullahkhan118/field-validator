import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.buildconfig)
    `java-gradle-plugin`
    alias(libs.plugins.plugin.publish)
}

group = "io.github.abdullahkhan118.fieldvalidator"
version = libs.versions.fieldvalidator.get()

dependencies {
    // Only the types needed to describe "add this compiler plugin to kotlinc's classpath".
    // This module does NOT depend on :compiler-plugin, it only needs its Maven coordinates.
    compileOnly(libs.kotlin.gradle.plugin.api)

    testImplementation(libs.kotlin.gradle.plugin.api)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }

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
    // Older Kotlin lines with their own compiler-plugin artifact (compiler-plugin/kotlin-<version>).
    buildConfigField("OLDER_KOTLIN_LINES", libs.versions.kotlin24.get().split('.').take(2).joinToString("."))
    buildConfigField("ANNOTATIONS_ARTIFACT", "annotations")
    buildConfigField("RUNTIME_ARTIFACT", "runtime")
    // Must match the id in intellij-plugin/build.gradle.kts and its plugin.xml.
    buildConfigField("INTELLIJ_PLUGIN_ID", "io.github.abdullahkhan118.fieldvalidator.intellij")
}

// Published to the Gradle Plugin Portal (not Maven Central) so consumers need no extra repository.
gradlePlugin {
    website.set("https://github.com/abdullahkhan118/field-validator")
    vcsUrl.set("https://github.com/abdullahkhan118/field-validator.git")
    plugins {
        create("fieldValidatorPlugin") {
            id = "io.github.abdullahkhan118.fieldvalidator"
            implementationClass =
                "io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle.FieldValidatorGradlePlugin"
            displayName = "field-validator"
            description = "Makes invalid objects impossible: compiler-plugin constraint checks inserted into constructors"
            tags.set(listOf("kotlin", "validation", "compiler-plugin"))
        }
    }
}

publishing {
    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/abdullahkhan118/field-validator")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                password = System.getenv("GITHUB_TOKEN")
            }
        }
    }
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("compiler-plugin-gradle")
            description.set("Gradle plugin that applies the field-validator compiler plugin")
            inceptionYear.set("2026")
            url.set("https://github.com/abdullahkhan118/field-validator")
            licenses {
                license {
                    name.set("The Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    distribution.set("repo")
                }
            }
            developers {
                developer {
                    id.set("abdullahkhan118")
                    name.set("Abdullah Khan")
                    url.set("https://github.com/abdullahkhan118")
                }
            }
            scm {
                url.set("https://github.com/abdullahkhan118/field-validator")
                connection.set("scm:git:git://github.com/abdullahkhan118/field-validator.git")
                developerConnection.set("scm:git:ssh://git@github.com/abdullahkhan118/field-validator.git")
            }
        }
    }
}
