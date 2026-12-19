import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * End-to-end tests of compiler-plugin-kotlin-2.4: the real Kotlin 2.4 compiler compiles snippets with that plugin jar,
 * and the tests run the result. (kctfork is tied to one Kotlin version, so it is not used here.)
 */
plugins {
    alias(libs.plugins.kotlin.jvm)
}

val plugin24 by configurations.creating { isTransitive = false }

dependencies {
    // Resolved to the compiler-plugin included build by dependency substitution.
    plugin24("${project.group}:compiler-plugin-kotlin-2.4:${project.version}")
    testImplementation(project(":annotations"))
    testImplementation(project(":runtime"))
    testImplementation(libs.kotlin24.compiler.embeddable)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "1g"
    inputs.files(plugin24)
    val pluginJar = plugin24.elements.map { it.single().asFile.absolutePath }
    val annotationsJar = project(":annotations").tasks.named<Jar>("jvmJar").flatMap { it.archiveFile }
    val runtimeJar = project(":runtime").tasks.named<Jar>("jvmJar").flatMap { it.archiveFile }
    dependsOn(":annotations:jvmJar", ":runtime:jvmJar")
    doFirst {
        systemProperty("fieldvalidator.plugin24", pluginJar.get())
        systemProperty("fieldvalidator.classpath", listOf(annotationsJar.get().asFile, runtimeJar.get().asFile).joinToString(File.pathSeparator))
    }
}
