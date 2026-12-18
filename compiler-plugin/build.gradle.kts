import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.maven.publish)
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

// Maven Central publishing. Secrets (Central Portal token, GPG key) are never in the repo; they
// come from ORG_GRADLE_PROJECT_* environment variables (GitHub Actions secrets).
mavenPublishing {
    publishToMavenCentral()
    // Signing needs a key: skip it for local publishing and pull-request builds.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    coordinates(group.toString(), "compiler-plugin", version.toString())
    pom {
        name.set("compiler-plugin")
        description.set("Kotlin compiler plugin (FIR + IR) that inserts constraint checks into constructors")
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
