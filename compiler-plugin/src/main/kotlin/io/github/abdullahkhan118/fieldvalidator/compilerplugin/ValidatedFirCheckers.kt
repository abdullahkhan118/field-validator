package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactoryToRendererMap
import org.jetbrains.kotlin.diagnostics.KtDiagnosticsContainer
import org.jetbrains.kotlin.diagnostics.SourceElementPositioningStrategies
import org.jetbrains.kotlin.diagnostics.error0
import org.jetbrains.kotlin.diagnostics.error1
import org.jetbrains.kotlin.diagnostics.error2
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.diagnostics.rendering.BaseDiagnosticRendererFactory
import org.jetbrains.kotlin.diagnostics.rendering.CommonRenderers
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.DeclarationCheckers
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirDeclarationChecker
import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirCollectionLiteral
import org.jetbrains.kotlin.fir.FirEvaluatorResult
import org.jetbrains.kotlin.fir.expressions.FirExpressionEvaluator
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.types.classId
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds
import java.math.BigDecimal
import java.util.regex.PatternSyntaxException

/**
 * Compile-time (FIR) checks of the constraint annotations themselves, reported at the
 * annotation's own source location like any built-in Kotlin error:
 *
 * - the annotation does not match the property type (`numeric.int.Range` on a `String`),
 * - `@Pattern` with a regex that does not compile,
 * - `@Range` with `min > max`,
 * - `@Distinct` with no values,
 * - a constraint on anything but a primary-constructor parameter (a body-declared property,
 *   a function or secondary-constructor parameter): not supported in v0.1.0, so an error instead
 *   of a silently ignored annotation.
 *
 * FIR (the frontend) is the only phase that can attach an error to the annotation's source
 * location in the same pass as Kotlin's own type errors; IR only runs on already-valid code.
 */
private object FirValidationErrors : KtDiagnosticsContainer() {
    val MISMATCHED_CONSTRAINT_TYPE by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val INVALID_REGEX by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val RANGE_MIN_GREATER_THAN_MAX by error2<PsiElement, String, String>(SourceElementPositioningStrategies.DEFAULT)
    val EMPTY_DISTINCT by error0<PsiElement>(SourceElementPositioningStrategies.DEFAULT)
    val UNSUPPORTED_CONSTRAINT_TARGET by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)

    override fun getRendererFactory(): BaseDiagnosticRendererFactory = Messages

    /** Supplies the human-readable message for each diagnostic above. */
    object Messages : BaseDiagnosticRendererFactory() {
        override val MAP by KtDiagnosticFactoryToRendererMap("FieldValidator") { map ->
            map.put(
                MISMATCHED_CONSTRAINT_TYPE,
                "This constraint annotation applies to {0} properties, but the property has a different type.",
                CommonRenderers.STRING,
            )
            map.put(INVALID_REGEX, "Invalid regular expression: {0}", CommonRenderers.STRING)
            map.put(
                RANGE_MIN_GREATER_THAN_MAX,
                "@Range min ({0}) is greater than max ({1}), so no value can satisfy it.",
                CommonRenderers.STRING,
                CommonRenderers.STRING,
            )
            map.put(EMPTY_DISTINCT, "@Distinct needs at least one allowed value, otherwise no value can satisfy it.")
            map.put(
                UNSUPPORTED_CONSTRAINT_TARGET,
                "Constraints are only supported on primary constructor parameters ({0}). " +
                    "Declare the value as a constructor parameter, for example `class A(@Range(min = 1) val x: Int)`.",
                CommonRenderers.STRING,
            )
        }
    }
}

private const val ANNOTATIONS_PREFIX = "$ANNOTATIONS_PACKAGE."

/** The Kotlin type each constraint-annotation package is meant to be used on. */
private val EXPECTED_TYPE_BY_ANNOTATION_PACKAGE: Map<String, ClassId> = mapOf(
    "${ANNOTATIONS_PREFIX}numeric.int" to StandardClassIds.Int,
    "${ANNOTATIONS_PREFIX}numeric.long" to StandardClassIds.Long,
    "${ANNOTATIONS_PREFIX}numeric.double" to StandardClassIds.Double,
    "${ANNOTATIONS_PREFIX}numeric.float" to StandardClassIds.Float,
    "${ANNOTATIONS_PREFIX}numeric.short" to StandardClassIds.Short,
    "${ANNOTATIONS_PREFIX}numeric.byte" to StandardClassIds.Byte,
    "${ANNOTATIONS_PREFIX}string" to StandardClassIds.String,
)

private fun FirAnnotation.constraintClassId(): ClassId? =
    annotationTypeRef.coneType.classId?.takeIf { it.packageFqName.asString().startsWith(ANNOTATIONS_PREFIX) }

/** Evaluates the constant annotation argument [name] (`null` when absent or not a constant). */
private fun FirAnnotation.evaluatedArgument(name: String, session: FirSession): Any? {
    val result = FirExpressionEvaluator.evaluateAnnotationArguments(this, session)[Name.identifier(name)]
    return (result as? FirEvaluatorResult.Evaluated)?.result
}

private fun Any?.literalValue(): Any? = (this as? FirLiteralExpression)?.value

/** Reports every problem with the constraint [annotations] found on a value of type [actualType]. */
context(context: CheckerContext, reporter: DiagnosticReporter)
private fun checkAnnotations(annotations: List<FirAnnotation>, actualType: ClassId?) {
    val session = context.session
    annotations.forEach { annotation ->
        val classId = annotation.constraintClassId() ?: return@forEach
        val source = annotation.source ?: return@forEach
        val packageName = classId.packageFqName.asString()
        val expected = EXPECTED_TYPE_BY_ANNOTATION_PACKAGE[packageName] ?: return@forEach

        if (actualType != expected) {
            reporter.reportOn(source, FirValidationErrors.MISMATCHED_CONSTRAINT_TYPE, expected.shortClassName.asString())
            return@forEach
        }

        when (classId.shortClassName.asString()) {
            "Pattern" -> {
                val regex = annotation.evaluatedArgument("regex", session).literalValue() as? String
                if (regex != null) {
                    try {
                        Regex(regex)
                    } catch (e: PatternSyntaxException) {
                        reporter.reportOn(source, FirValidationErrors.INVALID_REGEX, e.description ?: "invalid pattern")
                    }
                }
            }

            "Range" -> {
                val min = annotation.evaluatedArgument("min", session).literalValue() as? Number
                val max = annotation.evaluatedArgument("max", session).literalValue() as? Number
                if (min != null && max != null && min.compareToDecimal(max) > 0) {
                    reporter.reportOn(source, FirValidationErrors.RANGE_MIN_GREATER_THAN_MAX, min.toString(), max.toString())
                }
            }

            "Distinct" -> {
                val values = annotation.evaluatedArgument("values", session)
                if (values is FirCollectionLiteral && values.argumentList.arguments.isEmpty()) {
                    reporter.reportOn(source, FirValidationErrors.EMPTY_DISTINCT)
                }
            }
        }
    }
}

/** Compares two numbers of the same kind without floating-point surprises; `NaN`/infinity compare as equal (skipped). */
private fun Number.compareToDecimal(other: Number): Int = try {
    BigDecimal(toString()).compareTo(BigDecimal(other.toString()))
} catch (_: NumberFormatException) {
    0
}

/** Reports a constraint annotation on something that is not a primary-constructor parameter. */
context(context: CheckerContext, reporter: DiagnosticReporter)
private fun reportUnsupportedTarget(annotations: List<FirAnnotation>, reason: String) {
    annotations.forEach { annotation ->
        if (annotation.constraintClassId() == null) return@forEach
        val source = annotation.source ?: return@forEach
        reporter.reportOn(source, FirValidationErrors.UNSUPPORTED_CONSTRAINT_TARGET, reason)
    }
}

/**
 * Properties: a property declared by a primary-constructor parameter is checked like the
 * parameter (this is where `@property:` and `@field:` annotations are visible); any other
 * property carrying a constraint is unsupported.
 */
private object ConstraintAnnotationPropertyChecker : FirDeclarationChecker<FirProperty>(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirProperty) {
        val annotations = declaration.annotations + declaration.backingField?.annotations.orEmpty()
        if (annotations.none { it.constraintClassId() != null }) return
        val kind = declaration.source?.kind
        // Generated declarations (copy(), serializers, ...) copy annotations but are not user code.
        if (kind != KtRealSourceElementKind && kind !is KtFakeSourceElementKind.PropertyFromParameter) return
        if (kind is KtFakeSourceElementKind.PropertyFromParameter) {
            checkAnnotations(annotations.distinctBy { it.source }, declaration.returnTypeRef.coneType.classId)
        } else {
            reportUnsupportedTarget(annotations, "this is a property declared in the class body")
        }
    }
}

/** Parameters: only primary-constructor parameters may carry constraints. */
private object ConstraintAnnotationValueParameterChecker : FirDeclarationChecker<FirValueParameter>(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirValueParameter) {
        if (declaration.annotations.none { it.constraintClassId() != null }) return
        // Parameters of generated functions (data class copy(), serialization constructors) copy annotations.
        if (declaration.source?.kind != KtRealSourceElementKind) return
        val owner = context.containingDeclarations.lastOrNull()
        if (owner is FirConstructorSymbol && owner.isPrimary) {
            checkAnnotations(declaration.annotations, declaration.returnTypeRef.coneType.classId)
        } else {
            reportUnsupportedTarget(declaration.annotations, "this parameter does not belong to a primary constructor")
        }
    }
}

/** Registers both checkers. */
private object ValidationDeclarationCheckers : DeclarationCheckers() {
    override val propertyCheckers = setOf(ConstraintAnnotationPropertyChecker)
    override val valueParameterCheckers = setOf(ConstraintAnnotationValueParameterChecker)
}

/** Wires [ValidationDeclarationCheckers] into the FIR checker pipeline for this compilation. */
private class ValidatedFirCheckersExtension(session: FirSession) : FirAdditionalCheckersExtension(session) {
    override val declarationCheckers: DeclarationCheckers = ValidationDeclarationCheckers
}

/** The FIR-side registration entry point, analogous to [ValidatedCompilerPluginRegistrar] for IR. */
class ValidatedFirExtensionRegistrar : FirExtensionRegistrar() {
    override fun ExtensionRegistrarContext.configurePlugin() {
        registerDiagnosticContainers(FirValidationErrors)
        +::ValidatedFirCheckersExtension
    }
}
