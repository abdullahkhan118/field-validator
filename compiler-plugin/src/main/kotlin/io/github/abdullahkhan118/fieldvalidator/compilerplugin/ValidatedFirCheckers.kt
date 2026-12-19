package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactoryToRendererMap
import org.jetbrains.kotlin.diagnostics.KtDiagnosticsContainer
import org.jetbrains.kotlin.diagnostics.SourceElementPositioningStrategies
import org.jetbrains.kotlin.diagnostics.error1
import org.jetbrains.kotlin.diagnostics.error2
import org.jetbrains.kotlin.diagnostics.warning2
import org.jetbrains.kotlin.fir.analysis.checkers.expression.ExpressionCheckers
import org.jetbrains.kotlin.fir.analysis.checkers.expression.FirFunctionCallChecker
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.resolvedArgumentMapping
import org.jetbrains.kotlin.fir.expressions.unwrapArgument
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.diagnostics.rendering.BaseDiagnosticRendererFactory
import org.jetbrains.kotlin.diagnostics.rendering.CommonRenderers
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.DeclarationCheckers
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirDeclarationChecker
import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirFunctionChecker
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.types.isBoolean
import org.jetbrains.kotlin.fir.expressions.FirGetClassCall
import org.jetbrains.kotlin.fir.resolve.lookupSuperTypes
import org.jetbrains.kotlin.fir.resolve.toRegularClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.types.makeConeTypeDefinitelyNotNullOrNotNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.typeContext
import org.jetbrains.kotlin.fir.types.customAnnotations
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.FirEvaluatorResult
import org.jetbrains.kotlin.fir.expressions.FirExpressionEvaluator
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar
import org.jetbrains.kotlin.fir.declarations.utils.hasBackingField
import org.jetbrains.kotlin.fir.symbols.FirBasedSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.fir.types.classId
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.expressions.FirCollectionLiteral
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.ConeStarProjection
import org.jetbrains.kotlin.fir.types.constructClassLikeType
import org.jetbrains.kotlin.fir.types.isMarkedNullable
import org.jetbrains.kotlin.fir.types.isSubtypeOf
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName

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
    val MISMATCHED_CONSTRAINT_TYPE by error2<PsiElement, String, String>(SourceElementPositioningStrategies.DEFAULT)
    val INVALID_CONSTRAINT_ARGUMENT by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val NULLABLE_TYPE_NOT_ALLOWED by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val UNSUPPORTED_CONSTRAINT_TARGET by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val MISSING_CONSTRAINT_MESSAGE by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val INVALID_RULE by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val UNSUPPORTED_ELEMENT_CONSTRAINT by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val INVALID_CUSTOM_CONSTRAINT by error1<PsiElement, String>(SourceElementPositioningStrategies.DEFAULT)
    val CONSTANT_VIOLATES_CONSTRAINT by warning2<PsiElement, String, String>(SourceElementPositioningStrategies.DEFAULT)

    override fun getRendererFactory(): BaseDiagnosticRendererFactory = Messages

    /** Supplies the human-readable message for each diagnostic above. */
    object Messages : BaseDiagnosticRendererFactory() {
        override val MAP by KtDiagnosticFactoryToRendererMap("FieldValidator") { map ->
            map.put(
                MISMATCHED_CONSTRAINT_TYPE,
                "@{0} applies to {1}, but the annotated type is different.",
                CommonRenderers.STRING,
                CommonRenderers.STRING,
            )
            map.put(INVALID_CONSTRAINT_ARGUMENT, "{0}", CommonRenderers.STRING)
            map.put(
                NULLABLE_TYPE_NOT_ALLOWED,
                "@{0} contradicts a nullable type (null would fail it). Declare the type as non-null.",
                CommonRenderers.STRING,
            )
            map.put(
                UNSUPPORTED_CONSTRAINT_TARGET,
                "Constraints are supported on constructor parameters, class properties with a backing field, and parameters of constructors and functions with a body ({0}). " +
                    "For example `class A(@Range(min = 1) val x: Int)`.",
                CommonRenderers.STRING,
            )
            map.put(INVALID_CUSTOM_CONSTRAINT, "{0}", CommonRenderers.STRING)
            map.put(
                CONSTANT_VIOLATES_CONSTRAINT,
                "This value violates @{0} ({1}): the call always throws ValidationException.",
                CommonRenderers.STRING,
                CommonRenderers.STRING,
            )
            map.put(
                UNSUPPORTED_ELEMENT_CONSTRAINT,
                "A constraint on a type argument checks the elements of a Collection, Iterable or Array, or the keys and values of a Map, one level deep: {0}.",
                CommonRenderers.STRING,
            )
            map.put(
                INVALID_RULE,
                "@Check needs a member function of a class with no parameters that returns Boolean and has a body: {0}.",
                CommonRenderers.STRING,
            )
            map.put(
                MISSING_CONSTRAINT_MESSAGE,
                "@{0} needs a message: this module requires one on every constraint " +
                    "(fieldvalidator.requireMessages / fieldValidator '{' requireMessages '}'). Add message = \"...\" to it.",
                CommonRenderers.STRING,
            )
        }
    }
}

private val COLLECTION = ClassId.topLevel(FqName("kotlin.collections.Collection"))
private val MAP = ClassId.topLevel(FqName("kotlin.collections.Map"))
private val CHAR_SEQUENCE = ClassId.topLevel(FqName("kotlin.CharSequence"))
private val ITERABLE = ClassId.topLevel(FqName("kotlin.collections.Iterable"))

/** What the constraint specs need to know about [this] type. */
private fun ConeKotlinType.facts(session: FirSession): TypeFacts {
    val expanded = fullyExpandedType(session)
    fun isSubtype(id: ClassId, typeArguments: Int): Boolean = expanded.isSubtypeOf(
        id.constructClassLikeType(Array(typeArguments) { ConeStarProjection }, isMarkedNullable = true), session,
    )
    return TypeFacts(
        fqName = expanded.classId?.asFqNameString(),
        isNullable = expanded.isMarkedNullable,
        isText = isSubtype(CHAR_SEQUENCE, 0),
        isCollection = isSubtype(COLLECTION, 1),
        isMap = isSubtype(MAP, 2),
    )
}

private fun FirAnnotation.specOrNull(): ConstraintSpec? {
    val classId = annotationTypeRef.coneType.classId ?: return null
    if (classId.packageFqName.asString() != ANNOTATIONS_PACKAGE) return null
    return ConstraintSpecs.byName[classId.shortClassName.asString()]
}

/** Evaluates every constant argument of this annotation into plain Kotlin values. */
private fun FirAnnotation.plainValues(session: FirSession): AnnotationValues {
    fun plain(element: Any?): Any? = when (element) {
        is FirLiteralExpression -> element.value
        is FirCollectionLiteral -> element.argumentList.arguments.map { plain(it) }
        else -> null
    }
    val evaluated = FirExpressionEvaluator.evaluateAnnotationArguments(this, session)
    return AnnotationValues(
        evaluated.entries.associate { (name, result) ->
            name.asString() to plain((result as? FirEvaluatorResult.Evaluated)?.result)
        },
    )
}

/** Reports every problem with the constraint [annotations] found on a value of type [type]. */
context(context: CheckerContext, reporter: DiagnosticReporter)
private fun checkAnnotations(annotations: List<FirAnnotation>, type: ConeKotlinType, requireMessages: Boolean) {
    val session = context.session
    val facts = type.facts(session)
    annotations.forEach { annotation ->
        val spec = annotation.specOrNull()
        if (spec == null) {
            checkCustomConstraint(annotation, type, requireMessages)
            return@forEach
        }
        val source = annotation.source ?: return@forEach

        val values = annotation.plainValues(session)
        val category = spec.category(values)
        if (!category.accepts(facts)) {
            reporter.reportOn(source, FirValidationErrors.MISMATCHED_CONSTRAINT_TYPE, spec.label(values), category.description)
            return@forEach
        }
        if (spec.rejectsNullable && facts.isNullable) {
            reporter.reportOn(source, FirValidationErrors.NULLABLE_TYPE_NOT_ALLOWED, spec.annotation)
            return@forEach
        }
        spec.validate(values)?.let {
            reporter.reportOn(source, FirValidationErrors.INVALID_CONSTRAINT_ARGUMENT, it)
        }
        if (requireMessages && values.message.isBlank()) {
            reporter.reportOn(source, FirValidationErrors.MISSING_CONSTRAINT_MESSAGE, spec.annotation)
        }
    }
}

/**
 * Constraints written on type arguments (`List<@Email String>`): checked against the element type. Only the elements of
 * an `Iterable` / array and the keys and values of a `Map` are supported, one level deep.
 */
context(context: CheckerContext, reporter: DiagnosticReporter)
private fun checkElementAnnotations(type: ConeKotlinType, requireMessages: Boolean) {
    val session = context.session
    val expanded = type.fullyExpandedType()
    fun constraintsOn(t: ConeKotlinType) = t.customAnnotations.filter { it.specOrNull() != null }
    fun report(annotations: List<FirAnnotation>, reason: String) = annotations.forEach { annotation ->
        annotation.source?.let { reporter.reportOn(it, FirValidationErrors.UNSUPPORTED_ELEMENT_CONSTRAINT, reason) }
    }
    report(constraintsOn(expanded), "put a constraint on the whole value on the declaration, not on its type")
    val isMap = expanded.isSubtypeOf(MAP.constructClassLikeType(Array(2) { ConeStarProjection }, isMarkedNullable = true), session)
    val isElements = expanded.classId?.asFqNameString() == "kotlin.Array" ||
        expanded.isSubtypeOf(ITERABLE.constructClassLikeType(arrayOf(ConeStarProjection), isMarkedNullable = true), session)
    expanded.typeArguments.forEachIndexed { index, argument ->
        val argumentType = argument.type ?: return@forEachIndexed
        val constraints = constraintsOn(argumentType)
        val supported = (isMap && index <= 1) || (isElements && !isMap && index == 0)
        if (!supported) {
            report(constraints, "this type is not a Collection, Iterable, Array or Map")
        } else {
            checkAnnotations(constraints, argumentType, requireMessages)
        }
        argumentType.fullyExpandedType().typeArguments.forEach { nested ->
            nested.type?.let { report(constraintsOn(it), "only one level is supported; wrap the inner value in a value class instead") }
        }
    }
}

/** `true` if [type] or one of its type arguments carries a constraint annotation. */
private fun hasElementAnnotations(type: ConeKotlinType): Boolean =
    type.customAnnotations.any { it.specOrNull() != null } ||
        type.typeArguments.any { argument -> argument.type?.let { hasElementAnnotations(it) } == true }

private val CONSTRAINT_META = ClassId.topLevel(FqName(CONSTRAINT_META_ANNOTATION))
private val CONSTRAINT_VALIDATOR = ClassId.topLevel(FqName("$ANNOTATIONS_PACKAGE.ConstraintValidator"))

/** The `@Constraint(validatedBy = ...)` validator class of a custom constraint annotation, or `null`. */
context(context: CheckerContext)
private fun FirAnnotation.customValidator(): FirRegularClassSymbol? {
    val annotationClass = annotationTypeRef.coneType.toRegularClassSymbol(context.session) ?: return null
    val meta = annotationClass.resolvedAnnotationsWithArguments.firstOrNull { it.annotationTypeRef.coneType.classId == CONSTRAINT_META } ?: return null
    val getClass = meta.argumentMapping.mapping.values.firstOrNull() as? FirGetClassCall ?: return null
    return getClass.argument.resolvedType.toRegularClassSymbol(context.session)
}

/** `true` if this is a custom constraint annotation (meta-annotated with `@Constraint`). */
context(context: CheckerContext)
private fun FirAnnotation.isCustomConstraint(): Boolean = customValidator() != null

/** A custom `@Constraint`: the validator is an object whose type argument accepts the annotated type. */
context(context: CheckerContext, reporter: DiagnosticReporter)
private fun checkCustomConstraint(annotation: FirAnnotation, type: ConeKotlinType, requireMessages: Boolean) {
    val validator = annotation.customValidator() ?: return
    val source = annotation.source ?: return
    val session = context.session
    val name = annotation.annotationTypeRef.coneType.classId?.shortClassName?.asString() ?: "constraint"
    if (validator.classKind != ClassKind.OBJECT) {
        reporter.reportOn(source, FirValidationErrors.INVALID_CUSTOM_CONSTRAINT, "The validator of @$name, ${validator.name.asString()}, must be an object.")
        return
    }
    val accepted = lookupSuperTypes(listOf(validator), lookupInterfaces = true, deep = true, useSiteSession = session, substituteTypes = true)
        .firstOrNull { it.classId == CONSTRAINT_VALIDATOR }?.typeArguments?.firstOrNull()?.type ?: return
    val valueType = type.makeConeTypeDefinitelyNotNullOrNotNull(session.typeContext)
    if (!valueType.isSubtypeOf(accepted, session)) {
        reporter.reportOn(
            source, FirValidationErrors.INVALID_CUSTOM_CONSTRAINT,
            "@$name is validated by ${validator.name.asString()}, which accepts ${accepted.renderForMessage()}, but the annotated type is different.",
        )
        return
    }
    if (requireMessages && annotation.plainValues(session).message.isBlank()) {
        reporter.reportOn(source, FirValidationErrors.MISSING_CONSTRAINT_MESSAGE, name)
    }
}

private fun ConeKotlinType.renderForMessage(): String = classId?.shortClassName?.asString() ?: toString()

/** Reports a constraint annotation on something that is not a primary-constructor parameter. */
context(context: CheckerContext, reporter: DiagnosticReporter)
private fun reportUnsupportedTarget(annotations: List<FirAnnotation>, reason: String) {
    annotations.forEach { annotation ->
        if (annotation.specOrNull() == null) return@forEach
        val source = annotation.source ?: return@forEach
        reporter.reportOn(source, FirValidationErrors.UNSUPPORTED_CONSTRAINT_TARGET, reason)
    }
}

/**
 * Properties: a property declared by a primary-constructor parameter is checked like the
 * parameter (this is where `@property:` and `@field:` annotations are visible). A property declared in
 * the class body is supported when it has a backing field; computed, delegated, extension, top-level
 * and abstract properties have nothing to check and are reported.
 */
private class ConstraintAnnotationPropertyChecker(private val requireMessages: Boolean) : FirDeclarationChecker<FirProperty>(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirProperty) {
        val annotations = declaration.annotations + declaration.backingField?.annotations.orEmpty()
        val kind = declaration.source?.kind
        if (kind == KtRealSourceElementKind && hasElementAnnotations(declaration.returnTypeRef.coneType)) {
            checkElementAnnotations(declaration.returnTypeRef.coneType, requireMessages)
        }
        if (annotations.none { it.specOrNull() != null || it.isCustomConstraint() }) return
        // Generated declarations (copy(), serializers, ...) copy annotations but are not user code.
        if (kind != KtRealSourceElementKind && kind !is KtFakeSourceElementKind.PropertyFromParameter) return
        if (kind is KtFakeSourceElementKind.PropertyFromParameter) {
            checkAnnotations(annotations.distinctBy { it.source }, declaration.returnTypeRef.coneType, requireMessages)
        } else {
            val reason = unsupportedPropertyReason(declaration)
            if (reason == null) {
                checkAnnotations(annotations.distinctBy { it.source }, declaration.returnTypeRef.coneType, requireMessages)
            } else {
                reportUnsupportedTarget(annotations, reason)
            }
        }
    }

    /** `null` if a property declared in a class body can be checked, otherwise why not. */
    context(context: CheckerContext)
    private fun unsupportedPropertyReason(property: FirProperty): String? = when {
        property.isLocal -> "a local variable has no field to check"
        context.containingDeclarations.lastOrNull() !is FirClassSymbol<*> -> "only properties of a class are supported, not top-level ones"
        property.delegate != null -> "a delegated property has no field to check"
        property.receiverParameter != null -> "an extension property has no field to check"
        !property.symbol.hasBackingField -> "this property has no backing field (it is computed or abstract)"
        else -> null
    }
}

/** Parameters: allowed on constructors and on functions that have a body to put the check in. */
private class ConstraintAnnotationValueParameterChecker(private val requireMessages: Boolean) : FirDeclarationChecker<FirValueParameter>(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirValueParameter) {
        // Parameters of generated functions (data class copy(), serialization constructors) copy annotations.
        if (declaration.source?.kind != KtRealSourceElementKind) return
        if (hasElementAnnotations(declaration.returnTypeRef.coneType)) checkElementAnnotations(declaration.returnTypeRef.coneType, requireMessages)
        if (declaration.annotations.none { it.specOrNull() != null || it.isCustomConstraint() }) return
        val reason = unsupportedOwnerReason(context.containingDeclarations.lastOrNull())
        if (reason == null) {
            checkAnnotations(declaration.annotations, declaration.returnTypeRef.coneType, requireMessages)
        } else {
            reportUnsupportedTarget(declaration.annotations, reason)
        }
    }

    /** `null` if the owner can hold the check, otherwise why not. */
    private fun unsupportedOwnerReason(owner: FirBasedSymbol<*>?): String? = when (owner) {
        is FirConstructorSymbol -> if (owner.resolvedStatus.isExpect) "an expect constructor has no body" else null
        is FirNamedFunctionSymbol -> when {
            owner.resolvedStatus.isExpect -> "an expect function has no body"
            owner.resolvedStatus.isExternal -> "an external function has no body"
            owner.resolvedStatus.modality == Modality.ABSTRACT ->
                "an abstract or interface function without a body cannot hold the check, put the constraint on the implementation"
            else -> null
        }
        else -> "this parameter belongs to a lambda, accessor or other declaration that is not supported"
    }
}

/** `@Check` rules: a member function with no parameters, returning Boolean, with a body. */
private class RuleChecker(private val requireMessages: Boolean) : FirFunctionChecker(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirFunction) {
        val annotation = declaration.annotations.firstOrNull { it.isRule() } ?: return
        if (declaration.source?.kind != KtRealSourceElementKind) return
        val source = annotation.source ?: return
        val symbol = declaration.symbol as? FirNamedFunctionSymbol
        val owner = context.containingDeclarations.lastOrNull()
        val reason = when {
            symbol == null -> "only named functions can be rules"
            owner !is FirClassSymbol<*> -> "a top-level or local function has no object to check"
            owner.classKind == ClassKind.INTERFACE -> "put the rule on a class, not an interface"
            declaration.receiverParameter != null -> "an extension function cannot be a rule"
            declaration.valueParameters.isNotEmpty() -> "a rule takes no parameters"
            declaration.body == null -> "a rule needs a body"
            !declaration.returnTypeRef.coneType.fullyExpandedType().isBoolean -> "a rule returns Boolean"
            else -> null
        }
        if (reason != null) {
            reporter.reportOn(source, FirValidationErrors.INVALID_RULE, reason)
        } else if (requireMessages && annotation.plainValues(context.session).message.isBlank()) {
            reporter.reportOn(source, FirValidationErrors.MISSING_CONSTRAINT_MESSAGE, RULE_ANNOTATION)
        }
    }
}

private fun FirAnnotation.isRule(): Boolean {
    val classId = annotationTypeRef.coneType.classId ?: return false
    return classId.packageFqName.asString() == ANNOTATIONS_PACKAGE && classId.shortClassName.asString() == RULE_ANNOTATION
}

/** Registers the checkers. */
private class ValidationDeclarationCheckers(requireMessages: Boolean) : DeclarationCheckers() {
    override val propertyCheckers = setOf(ConstraintAnnotationPropertyChecker(requireMessages))
    override val valueParameterCheckers = setOf(ConstraintAnnotationValueParameterChecker(requireMessages))
    override val functionCheckers = setOf(RuleChecker(requireMessages))
}

/**
 * Warns about constant arguments that violate a constraint of the called constructor or function (`User(age = 5)` with
 * `@Range(min = 18)`): the call can only throw. A warning, not an error, because tests pass invalid values on purpose;
 * suppress it with `@Suppress("CONSTANT_VIOLATES_CONSTRAINT")`.
 */
private object ConstantArgumentChecker : FirFunctionCallChecker(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(expression: FirFunctionCall) {
        val mapping = expression.resolvedArgumentMapping ?: return
        mapping.forEach { (argument, parameter) ->
            val constant = argument.unwrapArgument().constantOrNull() ?: return@forEach
            val source = argument.source ?: return@forEach
            parameter.annotations.forEach { annotation ->
                val spec = annotation.specOrNull() ?: return@forEach
                val values = annotation.plainValues(context.session)
                val reason = ConstantEvaluation.violation(spec, values, constant) ?: return@forEach
                reporter.reportOn(source, FirValidationErrors.CONSTANT_VIOLATES_CONSTRAINT, spec.label(values), reason)
            }
        }
    }
}

/** A literal, or a negated numeric literal (`-2.5` is `2.5.unaryMinus()` in FIR). */
private fun FirExpression.constantOrNull(): Any? {
    if (this is FirLiteralExpression) return value
    val call = this as? FirFunctionCall ?: return null
    if (call.calleeReference.name.asString() != "unaryMinus" || call.argumentList.arguments.isNotEmpty()) return null
    return when (val value = (call.explicitReceiver as? FirLiteralExpression)?.value) {
        is Double -> -value
        is Float -> -value
        is Long -> -value
        is Int -> -value
        else -> null
    }
}

private object ValidationExpressionCheckers : ExpressionCheckers() {
    override val functionCallCheckers = setOf(ConstantArgumentChecker)
}

/** Wires [ValidationDeclarationCheckers] into the FIR checker pipeline for this compilation. */
private class ValidatedFirCheckersExtension(session: FirSession, requireMessages: Boolean) : FirAdditionalCheckersExtension(session) {
    override val declarationCheckers: DeclarationCheckers = ValidationDeclarationCheckers(requireMessages)
    override val expressionCheckers: ExpressionCheckers = ValidationExpressionCheckers
}

/**
 * The FIR-side registration entry point, analogous to [ValidatedCompilerPluginRegistrar] for IR.
 * [requireMessages]: every constraint annotation must have a non-blank `message` (off by default).
 */
class ValidatedFirExtensionRegistrar(private val requireMessages: Boolean = false) : FirExtensionRegistrar() {
    override fun ExtensionRegistrarContext.configurePlugin() {
        registerDiagnosticContainers(FirValidationErrors)
        +{ session: FirSession -> ValidatedFirCheckersExtension(session, requireMessages) }
        +::ValidationDeclarationGenerator
    }
}
