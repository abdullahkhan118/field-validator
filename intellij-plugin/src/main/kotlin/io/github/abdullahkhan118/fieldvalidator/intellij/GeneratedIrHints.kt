package io.github.abdullahkhan118.fieldvalidator.intellij

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSecondaryConstructor

/**
 * What field-validator's IR phase inserts, computed from the source so the editor can draw it next to the code:
 * the IDE never runs IR, so without these hints the `init { validate() }` call, the setter checks and the
 * function-entry checks would be invisible (the Kotlin plugin's own grey block only shows the FIR-declared
 * `validate()` member). The rules mirror the compiler plugin's `ClassProcessor` / `FunctionProcessor`.
 */
object GeneratedIrHints {

    /**
     * A grey block of [lines] shown below (or, if [above], above) the line containing [offset], indented like the
     * line of [anchor] plus [extraIndent] spaces.
     */
    data class Hint(val offset: Int, val above: Boolean, val lines: List<String>, val anchor: PsiElement, val extraIndent: Int = 0)

    fun collect(file: KtFile): List<Hint> {
        val hints = mutableListOf<Hint>()
        PsiTreeUtil.findChildrenOfType(file, KtClassOrObject::class.java).forEach { hints += forClass(it) }
        PsiTreeUtil.findChildrenOfType(file, KtFunction::class.java).forEach { function -> forFunction(function)?.let { hints += it } }
        return hints.sortedBy { it.offset }
    }

    fun forClass(declaration: KtClassOrObject): List<Hint> {
        if (declaration is KtClass && (declaration.isInterface() || declaration.isAnnotation())) return emptyList()
        val constructorParameters = declaration.primaryConstructorParameters
        val propertyParameters = constructorParameters.filter { it.hasValOrVar() && it.constraints().isNotEmpty() }
        val plainParameters = constructorParameters.filter { !it.hasValOrVar() && it.constraints().isNotEmpty() }
        val bodyProperties = declaration.body?.properties.orEmpty()
            .filter { it.constraints().isNotEmpty() && !it.hasDelegate() && (it.initializer != null || it.isVar || it.hasModifier(KtTokens.LATEINIT_KEYWORD) || it.getter == null) }
        if (propertyParameters.isEmpty() && plainParameters.isEmpty() && bodyProperties.isEmpty()) return emptyList()

        val taken = declaration.declarations.filterIsInstance<KtNamedFunction>()
            .filter { it.valueParameters.isEmpty() }.mapNotNull { it.name }.toSet()
        val validate = generatedName("validate", taken)
        val validateBody = generatedName("validateBody", taken)
        val body = declaration.body
        val hasPrimaryConstructor = declaration.hasPrimaryConstructor() || declaration.secondaryConstructors.isEmpty()
        val hints = mutableListOf<Hint>()

        // Start of the class: plain-parameter checks, then the init block for the constructor properties.
        val start = mutableListOf<String>()
        if (plainParameters.isNotEmpty() && hasPrimaryConstructor) {
            start += "// field-validator [IR]: first thing in the constructor, before any field is assigned"
            plainParameters.forEach { start += "//     checks ${it.name}: ${it.constraints().joinToString(" ")}" }
        }
        if (propertyParameters.isNotEmpty()) {
            start += "// field-validator [IR]: runs right after the constructor properties are assigned"
            start += "init {"
            start += "    $validate()"
            start += "}"
        }
        if (start.isNotEmpty()) {
            hints += if (body == null) {
                Hint(declaration.textRange.endOffset, false, listOf("{") + start.map { "    $it" } + "}", declaration)
            } else {
                Hint(body.lBrace?.textRange?.endOffset ?: body.textRange.startOffset, false, start, declaration, extraIndent = 4)
            }
        }

        // Properties declared in the class body: checked after every initializer has run.
        val checkedBodyProperties = bodyProperties.filter { !it.hasModifier(KtTokens.LATEINIT_KEYWORD) }
        if (checkedBodyProperties.isNotEmpty() && body != null) {
            if (hasPrimaryConstructor) {
                hints += Hint(
                    body.rBrace?.textRange?.startOffset ?: body.textRange.endOffset, true,
                    listOf(
                        "// field-validator [IR]: runs after every property initializer and init block",
                        "init {",
                        "    $validateBody()",
                        "}",
                    ),
                    declaration,
                    extraIndent = 4,
                )
            } else {
                declaration.secondaryConstructors.filter { it.delegatesToSuper() }.forEach { constructor ->
                    val end = constructor.bodyBlockExpression?.rBrace?.textRange?.startOffset ?: constructor.textRange.endOffset
                    hints += Hint(end, true, listOf("    $validateBody()  // field-validator [IR]: appended to this constructor"), constructor)
                }
            }
        }

        // Every constrained `var`: its setter checks the new value first.
        val mutable: List<KtNamedDeclaration> = propertyParameters.filter { it.isMutable } + bodyProperties.filter { it.isVar }
        mutable.forEach { property ->
            val constraints = (property as? KtParameter)?.constraints() ?: (property as KtProperty).constraints()
            val name = (property as? KtParameter)?.name ?: (property as KtProperty).name
            hints += Hint(
                property.textRange.endOffset, false,
                listOf("    set(value) { /* field-validator [IR]: checks $name ${constraints.joinToString(" ")} */ field = value }"),
                property,
            )
        }
        return hints
    }

    fun forFunction(function: KtFunction): Hint? {
        if (function !is KtNamedFunction && function !is KtSecondaryConstructor) return null
        if (function is KtNamedFunction && !function.hasBody()) return null
        val parameters = function.valueParameters.filter { it.constraints().isNotEmpty() }
        if (parameters.isEmpty()) return null
        val lines = listOf("// field-validator [IR]: checked on entry, before the body runs") +
            parameters.map { "//     ${it.name}: ${it.constraints().joinToString(" ")}" }
        val block = function.bodyBlockExpression
        return if (block?.lBrace != null) {
            Hint(block.lBrace!!.textRange.endOffset, false, lines.map { "    $it" }, function)
        } else {
            Hint(function.textRange.endOffset, false, lines, function)
        }
    }

    /** Same rule as the compiler plugin's GeneratedNames. */
    fun generatedName(base: String, taken: Set<String>): String =
        sequenceOf(base, "${base}Constraints", "$base\$fieldValidator").first { it !in taken }.let { if ('$' in it) "`$it`" else it }

    private fun KtSecondaryConstructor.delegatesToSuper(): Boolean = getDelegationCallOrNull()?.isCallToThis != true

    private fun KtParameter.constraints(): List<String> = annotationEntries.constraintTexts()
    private fun KtProperty.constraints(): List<String> = annotationEntries.constraintTexts()

    /** `@field:Range(min = 1)` -> `@Range(min = 1)` for the library's constraint annotations. */
    private fun List<KtAnnotationEntry>.constraintTexts(): List<String> =
        filter { it.shortName?.asString() in GeneratedCode.CONSTRAINT_ANNOTATIONS }
            .map { entry -> "@" + entry.text.removePrefix("@").substringAfter(':').let { if (entry.useSiteTarget == null) entry.text.removePrefix("@") else it } }
}
