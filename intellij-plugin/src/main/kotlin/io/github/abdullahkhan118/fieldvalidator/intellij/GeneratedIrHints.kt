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
     * A block of code [lines] drawn below (or, if [above], above) the line containing [offset], indented like the
     * line of [anchor] plus [extraIndent] columns, with an explanation shown as a [tooltip] on hover (the way the Kotlin
     * plugin presents its generated declarations). The lines are plain Kotlin, without comments.
     */
    data class Hint(
        val offset: Int,
        val above: Boolean,
        val lines: List<String>,
        val anchor: PsiElement,
        val tooltip: String,
        val extraIndent: Int = 0,
    )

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

        // Members are drawn at member indentation. For a class without a body the Kotlin plugin already draws the
        // surrounding braces around its own generated block, so no braces are added here.
        val startOffset = body?.lBrace?.textRange?.endOffset ?: declaration.textRange.endOffset

        if (plainParameters.isNotEmpty() && hasPrimaryConstructor) {
            hints += Hint(
                startOffset, false,
                listOf("constructor(...) {") + plainParameters.map { "    check(${it.name}) // ${it.constraints().joinToString(" ")}" } +
                    listOf("    // ...then the fields are assigned", "}"),
                declaration,
                "field-validator (IR): plain constructor parameters are checked first thing in the constructor, before any field is assigned.",
                extraIndent = 4,
            )
        }
        if (propertyParameters.isNotEmpty()) {
            hints += Hint(
                startOffset, false,
                listOf("init {", "    $validate()", "}"),
                declaration,
                "field-validator (IR): this init block runs right after the constructor properties are assigned and calls " +
                    "the generated $validate(), so an invalid instance never exists.",
                extraIndent = 4,
            )
        }

        // Properties declared in the class body: checked after every initializer has run.
        val checkedBodyProperties = bodyProperties.filter { !it.hasModifier(KtTokens.LATEINIT_KEYWORD) }
        if (checkedBodyProperties.isNotEmpty() && body != null) {
            if (hasPrimaryConstructor) {
                hints += Hint(
                    body.rBrace?.textRange?.startOffset ?: body.textRange.endOffset, true,
                    listOf("init {", "    $validateBody()", "}"),
                    declaration,
                    "field-validator (IR): this init block runs after every property initializer and init block of the class " +
                        "and calls the generated $validateBody(), which checks the properties declared in the body.",
                    extraIndent = 4,
                )
            } else {
                declaration.secondaryConstructors.filter { it.delegatesToSuper() }.forEach { constructor ->
                    val end = constructor.bodyBlockExpression?.rBrace?.textRange?.startOffset ?: constructor.textRange.endOffset
                    hints += Hint(
                        end, true, listOf("$validateBody()"), constructor,
                        "field-validator (IR): appended to the end of this constructor, after it has assigned the fields.",
                        extraIndent = 4,
                    )
                }
            }
        }

        // Every constrained `var`: its setter checks the new value first.
        val mutable: List<KtNamedDeclaration> = propertyParameters.filter { it.isMutable } + bodyProperties.filter { it.isVar }
        mutable.forEach { property ->
            val constraints = (property as? KtParameter)?.constraints() ?: (property as KtProperty).constraints()
            hints += Hint(
                property.textRange.endOffset, false,
                listOf("set(value) {", "    check(value) // ${constraints.joinToString(" ")}", "    field = value", "}"),
                property,
                "field-validator (IR): the setter checks every new value before assigning it; a rejected value leaves the old one.",
                extraIndent = 4,
            )
        }
        return hints
    }

    fun forFunction(function: KtFunction): Hint? {
        if (function !is KtNamedFunction && function !is KtSecondaryConstructor) return null
        if (function is KtNamedFunction && !function.hasBody()) return null
        val parameters = function.valueParameters.filter { it.constraints().isNotEmpty() }
        if (parameters.isEmpty()) return null
        val lines = parameters.map { "check(${it.name}) // ${it.constraints().joinToString(" ")}" }
        val tooltip = "field-validator (IR): checked on entry, before any of the body runs."
        val block = function.bodyBlockExpression
        return if (block?.lBrace != null) {
            Hint(block.lBrace!!.textRange.endOffset, false, lines, function, tooltip, extraIndent = 4)
        } else {
            Hint(function.textRange.endOffset, false, lines, function, tooltip, extraIndent = 4)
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
