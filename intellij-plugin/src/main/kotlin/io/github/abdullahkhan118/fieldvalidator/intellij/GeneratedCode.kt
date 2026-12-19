package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import java.nio.file.Files
import java.nio.file.Path

/**
 * Finds the views of generated code that the field-validator Gradle plugin writes on every build, KSP-style, to
 * `<module>/build/generated/field-validator/<compilation>/kotlin/<package>/`:
 * `<Class>.kt` for each constrained class and `<SourceFile>Functions.kt` for constrained functions.
 */
object GeneratedCode {
    const val ROOT = "build/generated/field-validator"

    /** Simple names of the library's constraint annotations (package `io.github.abdullahkhan118.fieldvalidator.annotations`). */
    /** Annotations that are not constraints on a value (rules). */
    val OTHER_ANNOTATIONS = setOf("Check", "Constraint")

    val CONSTRAINT_ANNOTATIONS = setOf(
        "Range", "DecimalRange", "Positive", "PositiveOrZero", "Negative", "NegativeOrZero", "NonZero", "OneOf",
        "Pattern", "NotBlank", "Email", "NotEmpty", "Size", "FixedSize", "AssertTrue", "AssertFalse",
        "Past", "PastOrPresent", "Future", "FutureOrPresent", "Digits",
    )

    /**
     * A generated view and the text to scroll to. [file] is set when the IDE already knows the file; otherwise
     * [diskPath] points at a file that exists on disk but is not in the IDE's file cache yet (fresh build output).
     */
    class Target(val file: VirtualFile?, val diskPath: Path?, val anchor: String)

    fun forClass(declaration: KtClassOrObject): Target? {
        val simpleName = declaration.name ?: return null
        val chain = generateSequence(declaration) { it.getStrictParentOfType<KtClassOrObject>() }.toList().asReversed()
        val displayName = chain.mapNotNull { it.name }.joinToString(".")
        return find(declaration.containingKtFile, "$displayName.kt", "class $simpleName ")
    }

    fun forFunction(function: KtFunction): Target? {
        if (!hasConstrainedParameters(function)) return null
        val file = function.containingKtFile
        val stem = file.name.removeSuffix(".kt")
        val anchor = when (function) {
            is KtSecondaryConstructor -> "entry of constructor ${displayName(function.getContainingClassOrObject())}("
            is KtNamedFunction -> {
                val owner = function.containingClassOrObject?.let { "${displayName(it)}.${function.name}" } ?: function.name
                "entry of $owner\n"
            }
            else -> return null
        }
        return find(file, "${stem}Functions.kt", anchor)
    }

    fun hasConstrainedParameters(function: KtFunction): Boolean =
        function.valueParameters.any { parameter ->
            parameter.annotationEntries.any { it.shortName?.asString() in CONSTRAINT_ANNOTATIONS }
        }

    /** `true` for files written by the field-validator Gradle plugin. */
    fun isView(file: VirtualFile): Boolean = file.extension == "kt" && file.path.contains("/$ROOT/")

    /** Opens the view and moves the caret to the class or function. Call on the UI thread. */
    fun open(project: Project, target: Target): Boolean {
        val file = target.file ?: target.diskPath?.let { LocalFileSystem.getInstance().refreshAndFindFileByNioFile(it) } ?: return false
        val text = VfsUtilCore.loadText(file)
        val offset = text.indexOf(target.anchor).let { if (it < 0) 0 else lineStart(text, it) }
        OpenFileDescriptor(project, file, offset).navigate(true)
        return true
    }

    private fun lineStart(text: String, index: Int): Int = text.lastIndexOf('\n', index - 1) + 1

    private fun displayName(declaration: KtClassOrObject): String =
        generateSequence(declaration) { it.getStrictParentOfType<KtClassOrObject>() }.toList().asReversed()
            .mapNotNull { it.name }.joinToString(".")

    /** Walks up from the source file to the module directory that holds the generated folder. */
    private fun find(ktFile: KtFile, fileName: String, anchor: String): Target? {
        val source = ktFile.originalFile.virtualFile ?: return null
        val compilation = if (ProjectFileIndex.getInstance(ktFile.project).isInTestSourceContent(source)) "test" else "main"
        val packagePath = ktFile.packageFqName.pathSegments().joinToString("/") { it.asString() }
        val relative = listOf(ROOT, compilation, "kotlin", packagePath, fileName).filter { it.isNotEmpty() }.joinToString("/")
        var directory = source.parent
        while (directory != null) {
            directory.findFileByRelativePath(relative)?.let { return Target(it, null, anchor) }
            if (directory.isInLocalFileSystem) {
                val onDisk = Path.of(directory.path, relative)
                if (Files.isRegularFile(onDisk)) return Target(null, onDisk, anchor)
            }
            directory = directory.parent
        }
        return null
    }
}
