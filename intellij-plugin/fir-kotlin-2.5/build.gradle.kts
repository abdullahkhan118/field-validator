import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

/*
 * The FIR half of field-validator's compiler plugin (declarations + compile errors), built so the IntelliJ
 * editor can run it, the way it runs kotlinx.serialization's FIR extension:
 * - against the plain `kotlin-compiler` (the IDE does not use the shaded `-embeddable` compiler that Gradle uses),
 * - against the exact Kotlin version embedded in the IDE line (here 2.5.x, e.g. IntelliJ 2026.3, whose editor runs 2.5.0-ij263).
 * The sources are the compiler plugin's own FIR files, copied at build time, so there is one source of truth.
 * The IntelliJ plugin bundles the jar and hands it to the editor (FieldValidatorFirPluginProvider).
 */
plugins {
    alias(libs.plugins.kotlin.jvm)
}

repositories { mavenCentral() }

val sharedSources = layout.buildDirectory.dir("generated/shared-fir-sources")

val copySharedFirSources by tasks.registering(Sync::class) {
    description = "Copies the compiler plugin's FIR sources, rewriting shaded IntelliJ imports for the IDE's compiler."
    from("../../compiler-plugin/src/main/kotlin/io/github/abdullahkhan118/fieldvalidator/compilerplugin") {
        include("ConstraintSpec.kt", "ConstantEvaluation.kt", "ValidationDeclarationGenerator.kt", "ValidatedFirCheckers.kt", "ValidatedCommandLineProcessor.kt")
        filter { line -> line.replace("org.jetbrains.kotlin.com.intellij.", "com.intellij.") }
    }
    into(sharedSources.map { it.dir("io/github/abdullahkhan118/fieldvalidator/compilerplugin") })
}

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir(sharedSources) }
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        // Runs inside the IDE: only use language and library features its embedded Kotlin (2.5) has.
        apiVersion.set(KotlinVersion.KOTLIN_2_5)
        languageVersion.set(KotlinVersion.KOTLIN_2_5)
    }
}

tasks.named("compileKotlin") { dependsOn(copySharedFirSources) }

dependencies {
    // Provided by the IDE at runtime.
    compileOnly(libs.kotlinc.ide.k25)
    compileOnly(kotlin("stdlib"))

    // The test runs the real 2.4 compiler with this jar as a plugin, like the editor does.
    testImplementation(libs.kotlinc.ide.k25)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.jar {
    archiveFileName.set("field-validator-fir-kotlin-2.5.jar")
}

tasks.test {
    useJUnitPlatform()
    dependsOn(tasks.jar)
    systemProperty("fieldvalidator.firJar", tasks.jar.get().archiveFile.get().asFile.absolutePath)
    systemProperty("fieldvalidator.annotationsSources", rootDir.resolve("../annotations/src/commonMain/kotlin").absolutePath)
}
