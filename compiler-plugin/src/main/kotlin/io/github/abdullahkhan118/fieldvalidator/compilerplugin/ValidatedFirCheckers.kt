package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactoryToRendererMap
import org.jetbrains.kotlin.diagnostics.SourceElementPositioningStrategies
import org.jetbrains.kotlin.diagnostics.error0
import org.jetbrains.kotlin.diagnostics.rendering.BaseDiagnosticRendererFactory
import org.jetbrains.kotlin.diagnostics.rendering.RootDiagnosticRendererFactory
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.DeclarationCheckers
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirDeclarationChecker
import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar
import org.jetbrains.kotlin.fir.types.classId
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * A FIR checker that reports a compile-time error when a constraint annotation from
 * `annotations.numeric.*` or `annotations.string` is applied to a property (or constructor
 * parameter) of the wrong type — e.g. `numeric.int.Range` on a `String`, or `string.Pattern` on
 * an `Int`.
 *
 * ## Why this needs to be FIR, not KSP or IR
 *
 * This is a genuinely different kind of problem from what `:processor` (KSP) or
 * `ValidatedIrGenerationExtension` (IR) solve:
 * - **KSP** could technically notice the same mismatch, but by the time it's generating
 *   `UserValidator.kt`, the *right* place to report the problem — a squiggly line under the
 *   annotation in `User.kt` — isn't something KSP can produce. A `KSPLogger.error(...)` call
 *   does report at a real source location, so this isn't strictly impossible in KSP either — but
 *   the mismatch would currently only surface as a confusing *compile error inside the generated
 *   file* (e.g. `target.name < 0` failing because `String` has no `<` against `Int`), which is
 *   the actual motivating problem here.
 * - **IR** runs after type-checking has already fully finished — by then, "is this annotation
 *   valid on this property" was never a question IR's phase is equipped to answer; IR only
 *   builds/mutates already-valid code.
 * - **FIR** is specifically the phase that resolves and type-checks everything, which is why a
 *   FIR checker is the only one of the three that can attach a real compiler error directly to
 *   the misused annotation's own source location, at the same point Kotlin reports its own
 *   built-in type errors.
 *
 * See `.claude/references/writing-compiler-extensions.md` for a from-scratch guide to this API
 * (registration mechanics, diagnostic factories, the renderer-registration step) — it is
 * considerably less documented and more version-fragile than KSP or even IR.
 */
private object FirValidationErrors {
    /** The one custom diagnostic this plugin defines — see [FirValidationErrorsRenderer] for its message. */
    val MISMATCHED_CONSTRAINT_TYPE by error0<PsiElement>(SourceElementPositioningStrategies.DEFAULT)
}

/**
 * Supplies the human-readable message for [FirValidationErrors.MISMATCHED_CONSTRAINT_TYPE], and
 * registers itself with the compiler's global renderer registry so that message actually gets
 * used when the diagnostic is printed (without this, the diagnostic would still correctly fail
 * the build, but with a generic fallback message instead of ours).
 */
private object FirValidationErrorsRenderer : BaseDiagnosticRendererFactory() {
    override val MAP = KtDiagnosticFactoryToRendererMap("FieldValidator").apply {
        put(
            FirValidationErrors.MISMATCHED_CONSTRAINT_TYPE,
            "This constraint annotation does not apply to this property's type.",
        )
    }

    init {
        // RootDiagnosticRendererFactory is itself a Kotlin `object` — from Kotlin code you
        // reference it directly (`RootDiagnosticRendererFactory.registerFactory(...)`), not via
        // `.INSTANCE`; that member only exists for Java-facing callers.
        RootDiagnosticRendererFactory.registerFactory(this)
    }
}

/** The Kotlin type each constraint-annotation package is meant to be used on. */
private val EXPECTED_TYPE_BY_ANNOTATION_PACKAGE: Map<String, ClassId> = mapOf(
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.int" to StandardClassIds.Int,
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.long" to StandardClassIds.Long,
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.double" to StandardClassIds.Double,
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.float" to StandardClassIds.Float,
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.short" to StandardClassIds.Short,
    "io.github.abdullahkhan118.fieldvalidator.annotations.numeric.byte" to StandardClassIds.Byte,
    "io.github.abdullahkhan118.fieldvalidator.annotations.string" to StandardClassIds.String,
)

/**
 * Reports [FirValidationErrors.MISMATCHED_CONSTRAINT_TYPE] for each of [annotations] whose
 * package names a specific expected type (see [EXPECTED_TYPE_BY_ANNOTATION_PACKAGE]) that
 * doesn't match [actualType].
 */
private fun checkAnnotationsMatchType(
    annotations: List<FirAnnotation>,
    actualType: ClassId?,
    source: KtSourceElement?,
    context: CheckerContext,
    reporter: DiagnosticReporter,
) {
    if (source == null) return
    annotations.forEach { annotation ->
        val annotationClassId = annotation.annotationTypeRef.coneType.classId ?: return@forEach
        val expectedType = EXPECTED_TYPE_BY_ANNOTATION_PACKAGE[annotationClassId.packageFqName.asString()] ?: return@forEach
        if (actualType != expectedType) {
            reporter.reportOn(source, FirValidationErrors.MISMATCHED_CONSTRAINT_TYPE, context)
        }
    }
}

/**
 * Checks a constraint annotation written with no use-site target, `@property:`, or `@field:` —
 * the last of those attaches to the property's *backing field*, not the property itself (the
 * same lesson `:processor`'s `ValidatorProcessor` and `ValidatedIrGenerationExtension` each had
 * to learn independently for KSP's and IR's own equivalents of this same annotation), so both
 * sources have to be merged rather than reading `declaration.annotations` alone.
 */
private object ConstraintAnnotationPropertyChecker : FirDeclarationChecker<FirProperty>(MppCheckerKind.Common) {
    override fun check(declaration: FirProperty, context: CheckerContext, reporter: DiagnosticReporter) {
        val annotations = declaration.annotations + declaration.backingField?.annotations.orEmpty()
        checkAnnotationsMatchType(
            annotations,
            declaration.returnTypeRef.coneType.classId,
            declaration.source,
            context,
            reporter,
        )
    }
}

/** Checks a constraint annotation written with no use-site target (defaults to the param), or `@param:`. */
private object ConstraintAnnotationValueParameterChecker : FirDeclarationChecker<FirValueParameter>(MppCheckerKind.Common) {
    override fun check(declaration: FirValueParameter, context: CheckerContext, reporter: DiagnosticReporter) {
        checkAnnotationsMatchType(
            declaration.annotations,
            declaration.returnTypeRef.coneType.classId,
            declaration.source,
            context,
            reporter,
        )
    }
}

/** Registers both [ConstraintAnnotationPropertyChecker] and [ConstraintAnnotationValueParameterChecker]. */
private object ValidationDeclarationCheckers : DeclarationCheckers() {
    override val propertyCheckers = setOf(ConstraintAnnotationPropertyChecker)
    override val valueParameterCheckers = setOf(ConstraintAnnotationValueParameterChecker)
}

/** Wires [ValidationDeclarationCheckers] into the FIR checker pipeline for this compilation. */
private class ValidatedFirCheckersExtension(session: FirSession) : FirAdditionalCheckersExtension(session) {
    override val declarationCheckers: DeclarationCheckers = ValidationDeclarationCheckers
}

/**
 * The FIR-side registration entry point — analogous to [ValidatedCompilerPluginRegistrar], but
 * for FIR extensions specifically (a `CompilerPluginRegistrar` can register several *kinds* of
 * extension; FIR and IR each have their own registrar-like mechanism underneath).
 */
class ValidatedFirExtensionRegistrar : FirExtensionRegistrar() {
    override fun ExtensionRegistrarContext.configurePlugin() {
        // Kotlin `object`s only run their `init` block on first access — force
        // FirValidationErrorsRenderer to load now (registering our custom message with
        // RootDiagnosticRendererFactory) rather than leaving it to chance whether anything else
        // ever touches it before a diagnostic actually needs rendering.
        FirValidationErrorsRenderer
        +::ValidatedFirCheckersExtension
    }
}
