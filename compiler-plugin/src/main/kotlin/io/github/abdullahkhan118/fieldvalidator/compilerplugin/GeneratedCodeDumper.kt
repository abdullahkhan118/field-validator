package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.util.FakeOverridesStrategy
import org.jetbrains.kotlin.ir.util.KotlinLikeDumpOptions
import org.jetbrains.kotlin.ir.util.dumpKotlinLike
import org.jetbrains.kotlin.ir.util.kotlinFqName
import java.io.File

/**
 * Writes a readable Kotlin-like listing of the code the plugin generated, so you can read it in your editor:
 * the private `$validate...` methods, the `init` blocks that call them, and the setter checks. IntelliJ never
 * shows this because it only runs the frontend (FIR), while the bodies and `init` blocks are added in IR.
 *
 * Files are written to `<dumpDir>/<fully.qualified.ClassName>.kt.txt` (functions: `functions/<owner>.kt.txt`).
 * The listing is the compiler's own "Kotlin-like" IR dump: it is meant for reading, not for compiling.
 */
internal class GeneratedCodeDumper(private val directory: File) {
    private val writtenThisRun = mutableSetOf<File>()

    private val options = KotlinLikeDumpOptions(
        printFileName = false,
        printFilePath = false,
        printFakeOverridesStrategy = FakeOverridesStrategy.NONE,
    )

    fun dump(irClass: IrClass) {
        val name = irClass.kotlinFqName.asString().ifEmpty { irClass.name.asString() }
        write(File(directory, "$name.kt.txt"), header("class $name") + irClass.dumpKotlinLike(options))
    }

    fun dump(ownerName: String, function: IrFunction) {
        write(File(File(directory, "functions"), "$ownerName.kt.txt"), header("function $ownerName") + function.dumpKotlinLike(options))
    }

    /** The first write of a file in this compilation replaces an old listing; later writes append to it. */
    private fun write(file: File, text: String) {
        file.parentFile.mkdirs()
        if (writtenThisRun.add(file)) file.writeText(text + "\n") else file.appendText("\n" + text + "\n")
    }

    private fun header(what: String): String =
        "// field-validator: generated view of $what (Kotlin-like IR dump, for reading only).\n" +
            "// Members and blocks whose names contain `\$` were added by the compiler plugin.\n\n"
}
