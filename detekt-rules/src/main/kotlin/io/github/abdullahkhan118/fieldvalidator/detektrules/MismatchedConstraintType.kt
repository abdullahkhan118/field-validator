package io.github.abdullahkhan118.fieldvalidator.detektrules

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.internal.RequiresTypeResolution
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.resolve.BindingContext
import org.jetbrains.kotlin.resolve.descriptorUtil.fqNameSafe

/** The Kotlin type each constraint-annotation package is meant to be used on. */
private val EXPECTED_TYPE_BY_ANNOTATION_PACKAGE: Map<String, String> = mapOf(
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.int" to "kotlin.Int",
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.long" to "kotlin.Long",
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.double" to "kotlin.Double",
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.float" to "kotlin.Float",
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.short" to "kotlin.Short",
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.byte" to "kotlin.Byte",
    "io.github.abdullahkhan118.fieldvalidator.annotations.string" to "kotlin.String",
)

/**
 * A Detekt rule that flags a constraint annotation (`@Range`, `@Pattern`, `@Distinct`) applied
 * to a property (or constructor parameter) whose type doesn't match the annotation's package —
 * e.g. `numeric.int.Range` on a `String`.
 *
 * This is a **lint-level, third independent implementation** of the same check
 * `ValidatedFirCheckers.kt`'s FIR checker performs at compile time. It's not sharing any code
 * with that checker — Detekt has no visibility into our compiler plugin, and vice versa. The two
 * exist for different reasons:
 * - The **FIR checker** produces a real compile error, unbypassable and unsuppressable, enforced
 *   for every build of this project including CI, but invisible in the editor while typing.
 * - **This rule** is a lint-level finding: suppressible (`@Suppress("MismatchedConstraintType")`),
 *   opt-out via detekt config, and — critically — visible live in the IDE via Detekt's official
 *   IntelliJ plugin, without this project needing to build or maintain any IntelliJ-platform code
 *   itself. See `.claude/references/compiler-plugins.md` for the fuller reasoning on why both
 *   layers exist rather than just one.
 *
 * ## Why this needs [RequiresTypeResolution]
 *
 * Telling a numeric annotation from a string one is easy from syntax alone (they're different
 * import paths) — but confirming *the property's type* requires knowing what `val name: String`
 * actually resolves to, which isn't decidable from the syntax tree alone (e.g. type aliases,
 * inferred types with no explicit type annotation at all). [RequiresTypeResolution] tells Detekt
 * to run this rule with real compiler type-resolution (`bindingContext`) available, at the cost
 * of this rule only running when Detekt itself is invoked with type resolution enabled (the
 * Gradle plugin does this automatically for the standard `detekt` task).
 */
class MismatchedConstraintType(config: Config) : Rule(config), RequiresTypeResolution {

    override val issue = Issue(
        id = javaClass.simpleName,
        severity = Severity.Defect,
        description = "A constraint annotation (@Range/@Pattern/@Distinct) is applied to a property whose type doesn't match the annotation's package.",
        debt = Debt.TEN_MINS,
    )

    override fun visitProperty(property: KtProperty) {
        super.visitProperty(property)
        checkAnnotations(property.annotationEntries, property)
    }

    override fun visitParameter(parameter: KtParameter) {
        super.visitParameter(parameter)
        checkAnnotations(parameter.annotationEntries, parameter)
    }

    private fun checkAnnotations(annotationEntries: List<KtAnnotationEntry>, element: KtElement) {
        if (annotationEntries.isEmpty()) return
        val actualType = resolvedTypeFqName(element) ?: return

        annotationEntries.forEach { annotationEntry ->
            val annotationFqName = bindingContext[BindingContext.ANNOTATION, annotationEntry]
                ?.fqName
                ?.asString()
                ?: return@forEach
            val annotationPackage = annotationFqName.substringBeforeLast('.')
            val expectedType = EXPECTED_TYPE_BY_ANNOTATION_PACKAGE[annotationPackage] ?: return@forEach

            if (actualType != expectedType) {
                report(
                    CodeSmell(
                        issue,
                        Entity.from(annotationEntry),
                        "This constraint annotation does not apply to this property's type.",
                    ),
                )
            }
        }
    }

    /** Resolves the declared/inferred type of a property or constructor parameter to its FQN. */
    private fun resolvedTypeFqName(element: KtElement): String? {
        val descriptor = when (element) {
            is KtProperty -> bindingContext[BindingContext.VARIABLE, element]
            is KtParameter -> bindingContext[BindingContext.VALUE_PARAMETER, element]
            else -> null
        } ?: return null
        return descriptor.type.constructor.declarationDescriptor?.fqNameSafe?.asString()
    }
}
