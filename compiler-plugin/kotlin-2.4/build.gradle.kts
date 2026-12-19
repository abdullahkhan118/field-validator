import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.maven.publish)
}

group = "io.github.abdullahkhan118.fieldvalidator"
version = libs.versions.fieldvalidator.get()

/*
 * The compiler plugin built from the same sources against Kotlin 2.4 (consumers on Kotlin 2.4.x get this artifact;
 * the Gradle plugin picks it). Compiler plugins only run in the compiler version they were compiled against.
 */
sourceSets.main {
    kotlin.srcDir("../src/main/kotlin")
    resources.srcDir("../src/main/resources")
}

dependencies {
    compileOnly(libs.kotlin24.compiler.embeddable)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // Runs inside a Kotlin 2.4 compiler.
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4)
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4)
    }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

// Maven Central publishing. Secrets (Central Portal token, GPG key) are never in the repo; they
// come from ORG_GRADLE_PROJECT_* environment variables (GitHub Actions secrets).
mavenPublishing {
    publishToMavenCentral()
    // Signing needs a key: skip it for local publishing and pull-request builds.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    coordinates(group.toString(), "compiler-plugin-kotlin-2.4", version.toString())
    pom {
        name.set("compiler-plugin-kotlin-2.4")
        description.set("field-validator's Kotlin compiler plugin, built for Kotlin 2.4")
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

// GitHub Packages (Maven registry). In GitHub Actions the built-in GITHUB_TOKEN is enough.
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
}
