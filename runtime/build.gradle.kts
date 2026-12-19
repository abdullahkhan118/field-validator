import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.maven.publish)
    alias(libs.plugins.kotlin.serialization)
}

// Multiplatform: common checks in commonMain; BigInteger/BigDecimal and date-time checks in jvmMain.
kotlin {
    jvmToolchain(21)
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    js { nodejs() }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { nodejs() }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmWasi()
    macosArm64()
    iosArm64()
    iosSimulatorArm64()
    linuxX64()
    linuxArm64()
    mingwX64()
    sourceSets {
        commonMain.dependencies {
            // checkCustom takes the annotations module's ConstraintValidator.
            api(project(":annotations"))
            implementation(libs.kotlinx.serialization.json)
        }
    }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

// Maven Central publishing. Secrets (Central Portal token, GPG key) are never in the repo; they
// come from ORG_GRADLE_PROJECT_* environment variables (GitHub Actions secrets).
mavenPublishing {
    publishToMavenCentral()
    // Signing needs a key: skip it for local publishing and pull-request builds.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()
    coordinates(group.toString(), "runtime", version.toString())
    pom {
        name.set("runtime")
        description.set("Runtime check functions and ValidationException for field-validator")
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
