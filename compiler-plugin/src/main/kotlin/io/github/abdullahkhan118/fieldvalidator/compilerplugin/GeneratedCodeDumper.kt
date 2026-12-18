package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.util.FakeOverridesStrategy
import org.jetbrains.kotlin.ir.util.KotlinLikeDumpOptions
import org.jetbrains.kotlin.ir.util.dumpKotlinLike
import org.jetbrains.kotlin.ir.util.kotlinFqName
import java.io.File

/**
 * Writes what the plugin generated, so it can be read in any editor, the way KSP output can:
 *
 * - `kotlin/<package>/<Class>.kt`: a readable Kotlin view of what the plugin added to the class, each part labelled
 *   `[FIR]` (frontend declarations) or `[IR]` (backend code). Valid Kotlin syntax, but not compiled.
 * - `kotlin/<package>/<SourceFile>Functions.kt`: the checks inserted at the entry of functions and constructors.
 * - `ir/<fully.qualified.Class>.ir.txt`: the compiler's raw Kotlin-like dump of the whole class after the plugin ran.
 *
 * IntelliJ cannot show this code in the source editor: it only runs bundled compiler plugins, and it never builds IR.
 */
internal class GeneratedCodeDumper(private val directory: File) {
    private val writtenThisRun = mutableSetOf<File>()

    private val rawOptions = KotlinLikeDumpOptions(
        printFileName = false,
        printFilePath = false,
        printFakeOverridesStrategy = FakeOverridesStrategy.NONE,
    )

    fun dump(irClass: IrClass, view: ClassView) {
        write(File(packageDirectory(view.packageName), "${view.displayName}.kt"), GeneratedSourceRenderer.render(view))
        val fqName = irClass.kotlinFqName.asString().ifEmpty { irClass.name.asString() }
        write(
            File(File(directory, "ir"), "$fqName.ir.txt"),
            "// field-validator: the compiler's raw Kotlin-like dump of class $fqName after the plugin ran (for reading only).\n\n" +
                irClass.dumpKotlinLike(rawOptions),
        )
    }

    fun dump(file: IrFile, view: FunctionView) {
        val stem = file.fileEntry.name.substringAfterLast('/').removeSuffix(".kt")
        val target = File(packageDirectory(file.packageFqName.asString()), "${stem}Functions.kt")
        val firstWrite = target !in writtenThisRun
        val text = (if (firstWrite) GeneratedSourceRenderer.header("functions in ${file.fileEntry.name.substringAfterLast('/')}", file.fileEntry.name.substringAfterLast('/'), file.packageFqName.asString()) else "") +
            GeneratedSourceRenderer.render(view)
        write(target, text)
    }

    private fun packageDirectory(packageName: String): File =
        packageName.split('.').filter { it.isNotEmpty() }.fold(File(directory, "kotlin")) { dir, part -> File(dir, part) }

    /** The first write of a file in this compilation replaces an old one; later writes append to it. */
    private fun write(file: File, text: String) {
        file.parentFile.mkdirs()
        if (writtenThisRun.add(file)) file.writeText(text) else file.appendText("\n" + text)
    }
}
