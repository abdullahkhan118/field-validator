package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irLong
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.builders.declarations.buildVariable
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irTry
import org.jetbrains.kotlin.ir.builders.irAs
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irWhile
import org.jetbrains.kotlin.ir.builders.irGetObject
import org.jetbrains.kotlin.ir.symbols.IrClassSymbol
import org.jetbrains.kotlin.ir.types.makeNotNull
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrDeclarationParent
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrConstructorCall
import org.jetbrains.kotlin.ir.expressions.impl.IrCatchImpl
import org.jetbrains.kotlin.ir.types.defaultType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.ir.declarations.IrValueParameter
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrVarargImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.util.isSubtypeOfClass
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * Builds the call to the `runtime` check function for one constraint. Used for constructor
 * parameters, setters and function parameters alike: the caller supplies the expression that reads
 * the value (a field, a parameter) and where the failure should be attributed.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal class CheckEmitter(private val context: IrPluginContext, file: IrFile, private val collectAll: Boolean = false) {
    private val finder = context.finderForSource(file)
    private val builtIns = context.irBuiltIns

    /**
     * The statements to insert for [checks] of one object or call. Fail-fast (default): the checks themselves, the
     * first violation throws. `collectAllViolations`: every check runs and the violations are thrown together:
     *
     * ```kotlin
     * val collector = ViolationCollector()
     * try { checkRange(...) } catch (e: ValidationException) { collector.add(e) }
     * ...
     * collector.throwIfAny()
     * ```
     */
    fun group(builder: IrBuilderWithScope, parent: IrDeclarationParent, checks: List<IrExpression>): List<IrStatement> {
        if (!collectAll || checks.isEmpty()) return checks
        val collectorClass = finder.findClass(ClassId(FqName(RUNTIME_PACKAGE), Name.identifier("ViolationCollector")))
            ?: error("field-validator: runtime class ViolationCollector not found; is the runtime on the classpath?")
        val exceptionClass = finder.findClass(ClassId(FqName(RUNTIME_PACKAGE), Name.identifier("ValidationException")))
            ?: error("field-validator: runtime class ValidationException not found")
        val add = collectorClass.owner.declarations.filterIsInstance<IrSimpleFunction>().single { it.name.asString() == "add" }
        val throwIfAny = collectorClass.owner.declarations.filterIsInstance<IrSimpleFunction>().single { it.name.asString() == "throwIfAny" }
        val constructor = collectorClass.owner.declarations.filterIsInstance<IrConstructor>().single()

        val collector = buildVariable(
            parent, builder.startOffset, builder.endOffset, IrDeclarationOrigin.DEFINED,
            Name.identifier("\$collector"), collectorClass.defaultType,
        ).apply { initializer = builder.irCall(constructor.symbol) }
        val guarded = checks.map { check ->
            val caught = buildVariable(
                parent, check.startOffset, check.endOffset, IrDeclarationOrigin.CATCH_PARAMETER,
                Name.identifier("e"), exceptionClass.defaultType,
            )
            val record = builder.irCall(add.symbol).apply {
                arguments[0] = builder.irGet(collector)
                arguments[1] = builder.irGet(caught)
            }
            builder.irTry(builtIns.unitType, check, listOf(IrCatchImpl(check.startOffset, check.endOffset, caught, record)), null)
        }
        val finish = builder.irCall(throwIfAny.symbol).apply { arguments[0] = builder.irGet(collector) }
        return listOf(collector) + guarded + finish
    }

    /**
     * @param className the owner shown in messages, e.g. `User` or `User.rename`
     * @param property the parameter or property name
     * @return the call, or `null` if no runtime overload fits [valueType] (the FIR checker has already
     * reported the mismatch in that case)
     */
    fun call(
        builder: IrBuilderWithScope,
        className: String,
        property: String,
        value: IrExpression,
        valueType: IrType,
        constraint: DecodedConstraint,
        /** Overrides [property] with a name computed at run time (per-element checks). */
        propertyExpression: IrExpression? = null,
    ): IrExpression? {
        constraint.validator?.let { return customCall(builder, className, property, value, valueType, constraint, it, propertyExpression) }
        val function = runtimeFunction(constraint.spec.runtimeFunction(constraint.values), valueType) ?: return null
        val extras = constraint.spec.extras(constraint.values)
        val lastParameter = function.owner.parameters.last()
        // Build the call at the annotation's source position: stack traces then show the annotation's line.
        val at = DeclarationIrBuilder(context, builder.scope.scopeOwnerSymbol, constraint.startOffset, constraint.endOffset)
        return at.irCall(function).apply {
            arguments[0] = at.irString(className)
            arguments[1] = propertyExpression ?: at.irString(property)
            arguments[2] = at.irString(constraint.values.message)
            arguments[3] = value
            extras.forEachIndexed { index, extra -> arguments[4 + index] = at.argument(extra, lastParameter) }
        }
    }

    /** `checkCustom<T>(className, property, message, value, Validator)` for a custom `@Constraint`. */
    private fun customCall(
        builder: IrBuilderWithScope,
        className: String,
        property: String,
        value: IrExpression,
        valueType: IrType,
        constraint: DecodedConstraint,
        validator: IrClassSymbol,
        propertyExpression: IrExpression?,
    ): IrExpression? {
        val function = finder.findFunctions(CallableId(FqName(RUNTIME_PACKAGE), Name.identifier("checkCustom"))).singleOrNull() ?: return null
        val at = DeclarationIrBuilder(context, builder.scope.scopeOwnerSymbol, constraint.startOffset, constraint.endOffset)
        return at.irCall(function).apply {
            typeArguments[0] = valueType.makeNotNull()
            arguments[0] = at.irString(className)
            arguments[1] = propertyExpression ?: at.irString(property)
            arguments[2] = at.irString(constraint.values.message)
            arguments[3] = value
            arguments[4] = at.irGetObject(validator)
        }
    }

    /**
     * Per-element checks of one container [value]:
     * ```kotlin
     * val elements = ConstraintElements(value, "tags", ELEMENTS)
     * while (elements.advance()) { checkEmail("User", elements.name(), "", elements.current() as String) }
     * ```
     */
    fun elementChecks(
        builder: IrBuilderWithScope,
        parent: IrDeclarationParent,
        className: String,
        property: String,
        value: IrExpression,
        element: ElementConstraints,
    ): IrExpression? {
        val cursorClass = finder.findClass(ClassId(FqName(RUNTIME_PACKAGE), Name.identifier("ConstraintElements"))) ?: return null
        fun member(name: String) = cursorClass.owner.declarations.filterIsInstance<IrSimpleFunction>().single { it.name.asString() == name }
        val constructor = cursorClass.owner.declarations.filterIsInstance<IrConstructor>().single()
        val cursor = buildVariable(
            parent, builder.startOffset, builder.endOffset, IrDeclarationOrigin.DEFINED, Name.identifier("\$elements"), cursorClass.defaultType,
        ).apply {
            initializer = builder.irCall(constructor.symbol).apply {
                arguments[0] = value
                arguments[1] = builder.irString(property)
                arguments[2] = builder.irInt(element.kind)
            }
        }
        fun onCursor(name: String) = builder.irCall(member(name).symbol).apply { arguments[0] = builder.irGet(cursor) }
        val checks = element.constraints.mapNotNull { constraint ->
            call(
                builder, className, property, builder.irAs(onCursor("current"), element.elementType), element.elementType, constraint,
                propertyExpression = onCursor("name"),
            )
        }
        if (checks.isEmpty()) return null
        val loop = builder.irWhile().apply {
            condition = onCursor("advance")
            body = builder.irBlock { checks.forEach { +it } }
        }
        return builder.irBlock {
            +cursor
            +loop
        }
    }

    /** [elementChecks] as source text for the generated-code view. */
    fun renderElements(className: String, property: String, valueText: String, element: ElementConstraints): List<String> {
        val source = when (element.kind) {
            KEYS -> "$valueText.keys"
            VALUES -> "$valueText.values"
            else -> valueText
        }
        val label = when (element.kind) {
            KEYS -> "$property.keys[i]"
            VALUES -> "$property.values[i]"
            else -> "$property[i]"
        }
        return element.constraints.mapNotNull { render(className, label, "element", element.elementType, it) }
            .map { "for (element in $source) $it" }
    }

    /** `checkRule(className, "<rule>", message, <this>.<rule>())` for a `@Check` rule function. */
    fun rule(builder: IrBuilderWithScope, className: String, rule: IrSimpleFunction, receiver: IrExpression, message: String, annotation: IrConstructorCall): IrExpression {
        val function = finder.findFunctions(CallableId(FqName(RUNTIME_PACKAGE), Name.identifier("checkRule"))).single()
        val at = DeclarationIrBuilder(context, builder.scope.scopeOwnerSymbol, annotation.startOffset, annotation.endOffset)
        return at.irCall(function).apply {
            arguments[0] = at.irString(className)
            arguments[1] = at.irString(rule.name.asString())
            arguments[2] = at.irString(message)
            arguments[3] = at.irCall(rule.symbol).apply { arguments[0] = receiver }
        }
    }

    /** [rule] as source text for the generated-code view. */
    fun renderRule(className: String, rule: IrSimpleFunction, message: String): String =
        "checkRule(className = ${GeneratedSourceRenderer.string(className)}, property = ${GeneratedSourceRenderer.string(rule.name.asString())}, " +
            "message = ${GeneratedSourceRenderer.string(message)}, value = this.${rule.name.asString()}())"

    /**
     * The same call as [call] would build, as Kotlin source text with the runtime function's parameter names, for
     * the generated-code view. [valueText] is how the checked value reads in source (`this.age`, `value`, `age`).
     */
    fun render(className: String, property: String, valueText: String, valueType: IrType, constraint: DecodedConstraint): String? {
        constraint.validator?.let { validator ->
            return "checkCustom(className = ${GeneratedSourceRenderer.string(className)}, property = ${GeneratedSourceRenderer.string(property)}, " +
                "message = ${GeneratedSourceRenderer.string(constraint.values.message)}, value = $valueText, validator = ${validator.owner.name.asString()})"
        }
        val function = runtimeFunction(constraint.spec.runtimeFunction(constraint.values), valueType) ?: return null
        val names = function.owner.parameters.map { it.name.asString() }
        val fixed = listOf(
            GeneratedSourceRenderer.string(className),
            GeneratedSourceRenderer.string(property),
            GeneratedSourceRenderer.string(constraint.values.message),
            valueText,
        )
        val named = mutableListOf<String>()
        fixed.forEachIndexed { index, text -> named += "${names[index]} = $text" }
        val varargs = mutableListOf<String>()
        constraint.spec.extras(constraint.values).forEachIndexed { index, arg ->
            when (arg) {
                is Arg.Long -> named += "${names[4 + index]} = ${GeneratedSourceRenderer.long(arg.value)}"
                is Arg.Int -> named += "${names[4 + index]} = ${modeConstant(function.owner.name.asString(), arg.value) ?: GeneratedSourceRenderer.int(arg.value)}"
                is Arg.Double -> named += "${names[4 + index]} = ${GeneratedSourceRenderer.double(arg.value)}"
                is Arg.Boolean -> named += "${names[4 + index]} = ${arg.value}"
                is Arg.Text -> named += "${names[4 + index]} = ${GeneratedSourceRenderer.string(arg.value)}"
                // A vararg stays positional (all earlier arguments are in position, so this is valid Kotlin).
                is Arg.Longs -> varargs += arg.values.map { GeneratedSourceRenderer.long(it) }
                is Arg.Doubles -> varargs += arg.values.map { GeneratedSourceRenderer.double(it) }
                is Arg.Texts -> varargs += arg.values.map { GeneratedSourceRenderer.string(it) }
            }
        }
        return "${function.owner.name.asString()}(${(named + varargs).joinToString(", ")})"
    }

    /** `checkSign(mode = 0)` reads as `mode = SIGN_POSITIVE`, using the runtime's own constant names. */
    private fun modeConstant(function: String, value: Int): String? = when (function) {
        "checkSign" -> listOf("SIGN_POSITIVE", "SIGN_POSITIVE_OR_ZERO", "SIGN_NEGATIVE", "SIGN_NEGATIVE_OR_ZERO", "SIGN_NON_ZERO")
        "checkTemporal" -> listOf("TIME_PAST", "TIME_PAST_OR_PRESENT", "TIME_FUTURE", "TIME_FUTURE_OR_PRESENT")
        else -> null
    }?.getOrNull(value)

    private fun IrBuilderWithScope.argument(arg: Arg, lastParameter: IrValueParameter): IrExpression = when (arg) {
        is Arg.Long -> irLong(arg.value)
        is Arg.Int -> irInt(arg.value)
        is Arg.Double -> IrConstImpl.double(startOffset, endOffset, builtIns.doubleType, arg.value)
        is Arg.Boolean -> IrConstImpl.boolean(startOffset, endOffset, builtIns.booleanType, arg.value)
        is Arg.Text -> irString(arg.value)
        is Arg.Longs -> vararg(lastParameter, arg.values.map { irLong(it) })
        is Arg.Doubles -> vararg(lastParameter, arg.values.map { IrConstImpl.double(startOffset, endOffset, builtIns.doubleType, it) })
        is Arg.Texts -> vararg(lastParameter, arg.values.map { irString(it) })
    }

    private fun IrBuilderWithScope.vararg(parameter: IrValueParameter, elements: List<IrExpression>): IrExpression =
        IrVarargImpl(startOffset, endOffset, parameter.type, parameter.varargElementType!!, elements)

    /** Finds the runtime overload whose `value` parameter accepts [valueType] (exact nullability first). */
    private fun runtimeFunction(name: String, valueType: IrType): IrSimpleFunctionSymbol? {
        val candidates = finder.findFunctions(CallableId(FqName(RUNTIME_PACKAGE), Name.identifier(name))).filter {
            val parameterClass = it.owner.parameters.getOrNull(3)?.type?.classOrNull ?: return@filter false
            valueType.classOrNull == parameterClass || valueType.isSubtypeOfClass(parameterClass)
        }
        return candidates.firstOrNull { it.owner.parameters[3].type.isMarkedNullable() == valueType.isMarkedNullable() }
            ?: candidates.firstOrNull { it.owner.parameters[3].type.isMarkedNullable() }
    }
}
