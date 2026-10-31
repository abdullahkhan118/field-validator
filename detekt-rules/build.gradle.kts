plugins {
    id("org.jetbrains.kotlin.jvm")
}

dependencies {
    // Provided by the detekt Gradle plugin's runtime classpath — must not be bundled, same
    // reasoning as :compiler-plugin's compileOnly(kotlin-compiler-embeddable).
    compileOnly(libs.detekt.api)

    testImplementation(libs.detekt.test)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    jvmToolchain(17)
}

tasks.test {
    useJUnitPlatform()
}
