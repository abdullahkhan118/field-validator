package io.github.abdullahkhan118.fieldvalidator.processor

import com.google.devtools.ksp.getDeclaredProperties
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSValueArgument
import com.google.devtools.ksp.symbol.Nullability
import com.google.devtools.ksp.validate
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.ksp.toClassName
import com.squareup.kotlinpoet.ksp.writeTo

private const val STRING_ANNOTATIONS_PACKAGE = "io.github.abdullahkhan118.fieldvalidator.annotations.string"
private const val RUNTIME_PACKAGE = "io.github.abdullahkhan118.fieldvalidator.runtime"

/** The simple names of every constraint annotation `emitPropertyChecks` knows how to check. */
private val CONSTRAINT_ANNOTATION_NAMES = setOf("Range", "Pattern", "Distinct")

/**
 * Generates a `<ClassName>Validator` object for every class that has at least one
 * constraint-annotated property — there's no separate marker annotation to opt a class in or
 * out of this; the presence of `@Range`/`@Pattern`/`@Distinct` on a property *is* the signal.
 * (An earlier design used a `@Validated` marker annotation on the class, independent of whether
 * it actually had any constraint annotations — dropped because the two could disagree: a
 * `@Validated` class with no constraints generated a pointless always-valid validator, and a
 * class with real constraint annotations but no `@Validated` had them silently ignored. Neither
 * failure was one the compiler could catch.)
 *
 * Each generated validator implements `Validator<ClassName>` and checks the constraint
 * annotations declared on the class's primary-constructor parameters, in declaration order:
 * `@Range`/`@Distinct` from any `annotations.numeric.*` package (Int, Long, Double, Float,
 * Short, Byte), and `@Pattern`/`@Distinct` from `annotations.string`. The first constraint
 * that fails throws a `ValidationException` immediately (fail-fast) — remaining checks and
 * fields are never evaluated for that call.
 *
 * The generated object is `private` (file-scoped) — see [generateValidator]'s KDoc for why that
 * doesn't stop `:compiler-plugin` from still calling it.
 */
class ValidatorProcessor(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger,
) : SymbolProcessor {

    /**
     * Called once per KSP round. Since "does this class qualify" depends on inspecting each
     * class's own properties rather than a single annotation we could hand `Resolver` to look
     * up directly, this walks every class KSP has newly seen this round (see [collectClasses]),
     * generating a validator for each one that qualifies and is fully resolvable, and returning
     * the rest so KSP retries them next round.
     */
    override fun process(resolver: Resolver): List<KSAnnotated> {
        // getNewFiles() — not getAllFiles() — is what keeps this correct across multiple KSP
        // rounds: only files that are new since the last round are considered, so a class this
        // processor already generated a validator for in an earlier round is never re-visited.
        val classDeclarations = resolver.getNewFiles()
            .flatMap { file -> collectClasses(file.declarations) }
            .toList()

        val (valid, invalid) = classDeclarations.partition { it.validate() }

        valid.filter(::hasConstraintAnnotatedProperty).forEach { classDecl ->
            generateValidator(classDecl)
        }

        // Handing back the unresolved symbols tells KSP to retry them on the next round
        // instead of silently dropping them.
        return invalid
    }

    /** Recursively collects every class in [declarations], including nested/inner classes. */
    private fun collectClasses(declarations: Sequence<KSDeclaration>): List<KSClassDeclaration> =
        declarations.filterIsInstance<KSClassDeclaration>().flatMap { classDecl ->
            listOf(classDecl) + collectClasses(classDecl.declarations)
        }.toList()

    /**
     * True if any of [classDecl]'s primary-constructor parameters carries a constraint
     * annotation (`@Range`, `@Pattern`, or `@Distinct`, from either use-site style — see
     * [generateValidator]'s parameter/property merge) — the sole signal this processor uses to
     * decide whether a class should get a generated validator at all.
     */
    private fun hasConstraintAnnotatedProperty(classDecl: KSClassDeclaration): Boolean {
        val propertiesByName = classDecl.getDeclaredProperties().associateBy { it.simpleName.asString() }
        return classDecl.primaryConstructor?.parameters.orEmpty().any { parameter ->
            val propName = parameter.name?.asString() ?: return@any false
            val property = propertiesByName[propName]
            val annotations = parameter.annotations + (property?.annotations ?: emptySequence())
            annotations.any { resolveAnnotationName(it) in CONSTRAINT_ANNOTATION_NAMES }
        }
    }

    /**
     * Resolves an annotation's actual *declared* simple name, not `annotation.shortName` (which
     * reflects whatever import alias the call site happens to use — e.g. a file mixing
     * `numeric.long.Range` and `numeric.int.Range` must alias one of them, and `shortName` would
     * then read e.g. "LongRange" instead of "Range").
     */
    private fun resolveAnnotationName(annotation: KSAnnotation): String =
        annotation.annotationType.resolve().declaration.simpleName.asString()

    /**
     * Emits a `<ClassName>Validator.kt` file containing an object that implements
     * `Validator<ClassName>`, with a `validate` function built from the per-parameter checks
     * in [emitPropertyChecks].
     *
     * The object is generated `private` (Kotlin's file-scoped visibility for top-level
     * declarations) so no hand-written source anywhere else in the project — not even `User.kt`
     * itself — can call `UserValidator.validate(...)` directly; the only intended caller is the
     * `<ClassName>Validator.validate(this)` call `:compiler-plugin` injects automatically. That
     * still works despite the `private` modifier: `:compiler-plugin` resolves and calls it via
     * `IrPluginContext.referenceClass`, which operates on the compiler's already-resolved IR
     * symbol table directly — visibility is a *source-level call-resolution* concept enforced by
     * the frontend, not a property of the IR declaration itself, so building an `IrCall` by hand
     * against a private symbol's `IrClassSymbol` is unaffected by it. See
     * `.claude/references/compiler-plugins.md` for the fuller reasoning and its one caveat
     * (`private` here is enforced by the Kotlin compiler for other *Kotlin* source, but isn't a
     * hard JVM-bytecode-level guarantee against reflection).
     */
    private fun generateValidator(classDecl: KSClassDeclaration) {
        val className = classDecl.toClassName()
        val validatorName = "${className.simpleName}Validator"
        val fileSpec = FileSpec.builder(className.packageName, validatorName)

        val validateFun = FunSpec.builder("validate")
            .addModifiers(KModifier.OVERRIDE)
            .addParameter("target", className)
            .returns(com.squareup.kotlinpoet.ClassName(RUNTIME_PACKAGE, "ValidationResult"))

        val code = CodeBlock.builder()

        // A constraint annotation with no explicit use-site target defaults to the
        // constructor *parameter* and is only visible via `KSValueParameter.annotations`;
        // one written `@field:X` (or `@property:X`) attaches to the property/field instead
        // and is only visible via `KSPropertyDeclaration.annotations`. Since either style is
        // valid call-site syntax, merge both sources per property rather than picking one.
        val propertiesByName = classDecl.getDeclaredProperties().associateBy { it.simpleName.asString() }
        classDecl.primaryConstructor?.parameters.orEmpty().forEach { parameter ->
            val propName = parameter.name?.asString() ?: return@forEach
            val property = propertiesByName[propName]
            val annotations = parameter.annotations + (property?.annotations ?: emptySequence())
            emitPropertyChecks(propName, parameter.type.resolve().nullability, annotations, code)
        }

        // Every check above throws on failure, so reaching this point means the target is valid.
        code.addStatement("return %T.valid", com.squareup.kotlinpoet.ClassName(RUNTIME_PACKAGE, "ValidationResult"))
        validateFun.addCode(code.build())

        val validatorObject = TypeSpec.objectBuilder(validatorName)
            .addModifiers(KModifier.PRIVATE)
            .addSuperinterface(
                com.squareup.kotlinpoet.ClassName(RUNTIME_PACKAGE, "Validator")
                    .parameterizedBy(className)
            )
            .addFunction(validateFun.build())
            .build()

        fileSpec.addType(validatorObject)

        val containingFile = classDecl.containingFile
        val dependencies = if (containingFile != null) {
            Dependencies(aggregating = false, containingFile)
        } else {
            Dependencies(aggregating = false)
        }

        fileSpec.build().writeTo(codeGenerator, dependencies)
    }

    /**
     * Appends an `if (...) throw ValidationException(...)` block for each constraint
     * annotation in [annotations], using [nullability] to decide the null-safe form of
     * each check.
     *
     * Checks are emitted in annotation declaration order and each throws immediately on
     * failure, so at most one violation is ever reported per `validate` call.
     */
    private fun emitPropertyChecks(
        propName: String,
        nullability: Nullability,
        annotations: Sequence<KSAnnotation>,
        code: CodeBlock.Builder,
    ) {
        val propAccess = "target.$propName"
        val isNullable = nullability == Nullability.NULLABLE

        annotations.forEach { annotation ->
            val annotationName = resolveAnnotationName(annotation)
            val qualifiedName = annotation.annotationType.resolve().declaration.qualifiedName?.asString()
            val isStringAnnotation = qualifiedName?.startsWith("$STRING_ANNOTATIONS_PACKAGE.") == true
            when (annotationName) {
                "Range" -> {
                    val min = rawArg(annotation, "min") ?: return@forEach
                    val max = rawArg(annotation, "max") ?: return@forEach
                    val minLiteral = numberLiteral(min)
                    val maxLiteral = numberLiteral(max)
                    val customMessage = stringArg(annotation, "message")?.takeIf { it.isNotEmpty() }

                    val minMessage = customMessage ?: "must be at least $min"
                    val minAccess = if (isNullable) {
                        "$propAccess?.let { it < $minLiteral } == true"
                    } else {
                        "$propAccess < $minLiteral"
                    }
                    code.beginControlFlow("if ($minAccess)")
                    throwViolation(code, propName, minMessage)
                    code.endControlFlow()

                    val maxMessage = customMessage ?: "must be at most $max"
                    val maxAccess = if (isNullable) {
                        "$propAccess?.let { it > $maxLiteral } == true"
                    } else {
                        "$propAccess > $maxLiteral"
                    }
                    code.beginControlFlow("if ($maxAccess)")
                    throwViolation(code, propName, maxMessage)
                    code.endControlFlow()
                }
                "Pattern" -> {
                    val regex = stringArg(annotation, "regex") ?: ".*"
                    val message = stringArg(annotation, "message")
                        ?.takeIf { it.isNotEmpty() }
                        ?: "must match pattern $regex"
                    if (isNullable) {
                        code.beginControlFlow("if ($propAccess != null && !Regex(%S).matches($propAccess))", regex)
                    } else {
                        code.beginControlFlow("if (!Regex(%S).matches($propAccess))", regex)
                    }
                    throwViolation(code, propName, message)
                    code.endControlFlow()
                }
                "Distinct" -> if (isStringAnnotation) {
                    val values = stringListArg(annotation, "values") ?: emptyList()
                    val message = stringArg(annotation, "message")
                        ?.takeIf { it.isNotEmpty() }
                        ?: "must be one of $values"
                    val allowed = stringSetLiteral(values)
                    if (isNullable) {
                        code.beginControlFlow("if ($propAccess != null && $propAccess !in %L)", allowed)
                    } else {
                        code.beginControlFlow("if ($propAccess !in %L)", allowed)
                    }
                    throwViolation(code, propName, message)
                    code.endControlFlow()
                } else {
                    val values = rawListArg(annotation, "values") ?: emptyList()
                    val message = stringArg(annotation, "message")
                        ?.takeIf { it.isNotEmpty() }
                        ?: "must be one of $values"
                    val allowed = numberSetLiteral(values)
                    if (isNullable) {
                        code.beginControlFlow("if ($propAccess != null && $propAccess !in %L)", allowed)
                    } else {
                        code.beginControlFlow("if ($propAccess !in %L)", allowed)
                    }
                    throwViolation(code, propName, message)
                    code.endControlFlow()
                }
            }
        }
    }

    /**
     * Renders a boxed numeric constant ([Int], [Long], [Double], [Float], [Short], or [Byte])
     * as Kotlin source that reproduces that exact type — e.g. `5L` for a `Long`, `(5).toShort()`
     * for a `Short` — since `Short`/`Byte` have no literal suffix of their own.
     */
    private fun numberLiteral(value: Any): String = when (value) {
        is Long -> "${value}L"
        is Float -> "${value}f"
        is Short -> "($value).toShort()"
        is Byte -> "($value).toByte()"
        else -> "$value"
    }

    /** Builds a `setOf("a", "b", ...)` expression from string constants, safely escaped via `%S`. */
    private fun stringSetLiteral(values: List<String>): CodeBlock {
        val builder = CodeBlock.builder().add("setOf(")
        values.forEachIndexed { index, value ->
            if (index > 0) builder.add(", ")
            builder.add("%S", value)
        }
        return builder.add(")").build()
    }

    /** Builds a `setOf(...)` expression from boxed numeric constants, typed via [numberLiteral]. */
    private fun numberSetLiteral(values: List<Any>): CodeBlock {
        val builder = CodeBlock.builder().add("setOf(")
        values.forEachIndexed { index, value ->
            if (index > 0) builder.add(", ")
            builder.add(numberLiteral(value))
        }
        return builder.add(")").build()
    }

    /** Emits `throw ValidationException(ValidationResult(listOf(ValidationError(field, message))))`. */
    private fun throwViolation(code: CodeBlock.Builder, field: String, message: String) {
        code.addStatement(
            "throw %T(%T(listOf(%T(%S, %S))))",
            com.squareup.kotlinpoet.ClassName(RUNTIME_PACKAGE, "ValidationException"),
            com.squareup.kotlinpoet.ClassName(RUNTIME_PACKAGE, "ValidationResult"),
            errorType(),
            field,
            message,
        )
    }

    private fun errorType() = com.squareup.kotlinpoet.ClassName(RUNTIME_PACKAGE, "ValidationError")

    /** Reads a `String`-typed argument named [name] off [annotation], or `null` if absent. */
    private fun stringArg(annotation: KSAnnotation, name: String): String? =
        (annotation.arguments.find { it.name?.asString() == name } as KSValueArgument?)?.value as? String

    /** Reads a boxed numeric argument named [name] off [annotation], or `null` if absent. */
    private fun rawArg(annotation: KSAnnotation, name: String): Any? =
        (annotation.arguments.find { it.name?.asString() == name } as KSValueArgument?)?.value

    /** Reads an `Array<String>`-typed argument named [name] off [annotation], or `null` if absent. */
    @Suppress("UNCHECKED_CAST")
    private fun stringListArg(annotation: KSAnnotation, name: String): List<String>? =
        (annotation.arguments.find { it.name?.asString() == name } as KSValueArgument?)?.value as? List<String>

    /**
     * Reads a numeric array-typed argument (`IntArray`, `LongArray`, `DoubleArray`,
     * `FloatArray`, `ShortArray`, or `ByteArray`) named [name] off [annotation], or `null`
     * if absent. KSP represents each element with its native boxed type.
     */
    @Suppress("UNCHECKED_CAST")
    private fun rawListArg(annotation: KSAnnotation, name: String): List<Any>? =
        (annotation.arguments.find { it.name?.asString() == name } as KSValueArgument?)?.value as? List<Any>
}

/** KotlinPoet's `ParameterizedTypeName.Companion.parameterizedBy` isn't imported directly to avoid a name clash. */
private fun com.squareup.kotlinpoet.ClassName.parameterizedBy(vararg typeArgs: com.squareup.kotlinpoet.TypeName) =
    com.squareup.kotlinpoet.ParameterizedTypeName.Companion.run {
        this@parameterizedBy.parameterizedBy(*typeArgs)
    }
