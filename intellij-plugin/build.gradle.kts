import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.intellij.platform)
}

group = "io.github.abdullahkhan118.fieldvalidator"
// Development builds get a unique version (0.0.0-dev.<yyyyMMddHHmm>) so Settings | Plugins shows which build
// is installed; releases use the library version as is.
version = libs.versions.fieldvalidator.get().let { base ->
    if (base.endsWith("-dev")) "$base." + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmm")) else base
}

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

// FIR-only builds of the compiler plugin, one per Kotlin version embedded in a supported IntelliJ line.
val firJars by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    firJars(project(":fir-kotlin-2.4"))
    firJars(project(":fir-kotlin-2.5"))
    intellijPlatform {
        intellijIdea(libs.versions.intellij.ide.get())
        bundledPlugin("org.jetbrains.kotlin")
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.opentest4j:opentest4j:1.3.0")
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        // Only use standard-library API that the oldest supported IDE (2025.3) already bundles.
        apiVersion.set(KotlinVersion.KOTLIN_2_2)
        languageVersion.set(KotlinVersion.KOTLIN_2_2)
    }
}

intellijPlatform {
    instrumentCode = false
    pluginConfiguration {
        id = "io.github.abdullahkhan118.fieldvalidator.intellij"
        name = "field-validator"
        version = project.version.toString()
        ideaVersion {
            sinceBuild = "253"
            untilBuild = provider { null }
        }
    }
    // Used by the release workflow when the secrets exist; nothing is needed for local builds.
    publishing {
        token = providers.environmentVariable("JETBRAINS_MARKETPLACE_TOKEN")
    }
    signing {
        certificateChain = providers.environmentVariable("PLUGIN_SIGNING_CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PLUGIN_SIGNING_PRIVATE_KEY")
        password = providers.environmentVariable("PLUGIN_SIGNING_PASSWORD")
    }
}

// Ship the FIR jars next to the plugin's lib/ (not on the plugin's own classpath): <plugin>/fir/*.jar
tasks.withType<org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask>().configureEach {
    from(firJars) { into(pluginName.map { "$it/fir" }) }
}

// A stable file name for "Install Plugin from Disk", whatever the version.
tasks.named<Zip>("buildPlugin") { archiveFileName.set("field-validator-intellij-plugin.zip") }

tasks.test {
    // The Kotlin plugin only runs in K2 mode on the supported IDEs.
    systemProperty("idea.kotlin.plugin.use.k2", "true")
    // Lets a test compare the plugin's list of constraint annotations with the annotations module.
    systemProperty("fieldvalidator.annotationsDir", rootDir.resolve("../annotations/src/commonMain/kotlin").absolutePath)
}
