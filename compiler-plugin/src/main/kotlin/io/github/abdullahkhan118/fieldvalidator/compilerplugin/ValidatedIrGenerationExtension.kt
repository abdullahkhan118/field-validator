package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irGetField
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irLong
import org.jetbrains.kotlin.ir.builders.irByte
import org.jetbrains.kotlin.ir.builders.irShort
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrProperty
import org.jetbrains.kotlin.ir.declarations.IrValueParameter
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrConstructorCall
import org.jetbrains.kotlin.ir.expressions.IrDelegatingConstructorCall
import org.jetbrains.kotlin.ir.expressions.IrEnumConstructorCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrVarargImpl
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.symbols.impl.IrAnonymousInitializerSymbolImpl
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.IrBuiltIns
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.util.parentClassOrNull
import org.jetbrains.kotlin.ir.util.primaryConstructor
import org.jetbrains.kotlin.ir.util.properties
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * Inserts the constraint checks into the classes whose primary-constructor parameters carry
 * field-validator annotations, so an instance with invalid values can never be observed.
 *
 * The strategy is order-independent with respect to the kotlinx.serialization plugin (see
 * `docs/design-notes.md`, Phase 2):
 *
 * - **Property parameters** (`val`/`var`, any visibility): one synthetic `init {}` block, placed
 *   right after the constructor-parameter properties, reads the backing fields and calls the
 *   runtime check functions. It runs for the primary constructor, `copy()`, secondary
 *   constructors (they delegate to the primary one) and value classes, and serialization copies
 *   it into its synthetic decoding constructor when it runs after us.
 * - **Plain parameters** (no property): checked in the primary constructor body right after the
 *   delegating super call, before any field is assigned.
 * - **Serialization's synthetic constructor**, if it already exists (serialization ran first):
 *   the same field-reading checks are appended to its body.
 *
 * Classes without any field-validator annotation are not touched.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
class ValidatedIrGenerationExtension : IrGenerationExtension {

    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        moduleFragment.files.forEach { file ->
            file.acceptChildrenVoid(object : IrVisitorVoid() {
                override fun visitElement(element: org.jetbrains.kotlin.ir.IrElement) {
                    element.acceptChildrenVoid(this)
                }

                override fun visitClass(declaration: IrClass) {
                    declaration.acceptChildrenVoid(this)
                    ClassProcessor(declaration, file, pluginContext).process()
                }
            })
        }
    }
}

/** A constructor parameter together with its decoded, de-duplicated constraints. */
private class ParameterConstraints(
    val parameter: IrValueParameter,
    /** The property declared by this parameter, or `null` for a plain parameter. */
    val property: IrProperty?,
    val constraints: List<Constraint>,
)

@OptIn(UnsafeDuringIrConstructionAPI::class)
private class ClassProcessor(
    private val irClass: IrClass,
    file: IrFile,
    private val context: IrPluginContext,
) {
    private val finder = context.finderForSource(file)
    private val builtIns: IrBuiltIns = context.irBuiltIns

    private val displayName: String =
        generateSequence(irClass) { it.parentClassOrNull }.toList().asReversed().joinToString(".") { it.name.asString() }

    fun process() {
        if (irClass.kind == ClassKind.INTERFACE || irClass.kind == ClassKind.ANNOTATION_CLASS) return
        val primary = irClass.primaryConstructor ?: return
        val thisReceiver = irClass.thisReceiver ?: return
        val parameters = collect(primary)
        if (parameters.isEmpty()) return

        val (propertyParams, plainParams) = parameters.partition { it.property != null }

        if (plainParams.isNotEmpty()) insertIntoPrimaryConstructor(primary, plainParams)
        if (propertyParams.isNotEmpty()) {
            insertInitBlock(propertyParams, thisReceiver)
            irClass.declarations.filterIsInstance<IrConstructor>()
                .filter { it.isSerializationConstructor() }
                .forEach { appendFieldChecks(it, propertyParams, thisReceiver) }
        }
    }

    private fun collect(primary: IrConstructor): List<ParameterConstraints> {
        val propertiesByName = irClass.properties.associateBy { it.name }
        return primary.parameters.filter { it.kind == IrParameterKind.Regular }.mapNotNull { parameter ->
            val property = propertiesByName[parameter.name]?.takeIf { it.isInitializedFrom(parameter) }
            val calls: List<IrConstructorCall> =
                parameter.annotations + property?.annotations.orEmpty() + property?.backingField?.annotations.orEmpty()
            val constraints = calls.distinctBy { it.dedupeKey() }.mapNotNull { it.toConstraint() }
            if (constraints.isEmpty()) null else ParameterConstraints(parameter, property, constraints)
        }
    }

    private fun IrProperty.isInitializedFrom(parameter: IrValueParameter): Boolean {
        val initializer = backingField?.initializer?.expression as? IrGetValue ?: return false
        return initializer.symbol == parameter.symbol
    }

    private fun IrConstructor.isSerializationConstructor(): Boolean =
        !isPrimary && parameters.lastOrNull()?.type?.classFqName?.asString() ==
            "kotlinx.serialization.internal.SerializationConstructorMarker"

    private fun insertIntoPrimaryConstructor(primary: IrConstructor, plainParams: List<ParameterConstraints>) {
        val body = primary.body as? IrBlockBody ?: return
        val builder = DeclarationIrBuilder(context, primary.symbol)
        val checks = plainParams.flatMap { entry ->
            entry.constraints.mapNotNull { checkCall(builder, entry, builder.irGet(entry.parameter), entry.parameter.type, it) }
        }
        val afterSuper = body.statements.indexOfFirst { it is IrDelegatingConstructorCall || it is IrEnumConstructorCall } + 1
        body.statements.addAll(afterSuper, checks)
    }

    private fun insertInitBlock(propertyParams: List<ParameterConstraints>, thisReceiver: IrValueParameter) {
        val initializer = context.irFactory.createAnonymousInitializer(
            UNDEFINED_OFFSET, UNDEFINED_OFFSET, IrDeclarationOrigin.DEFINED, IrAnonymousInitializerSymbolImpl(irClass.symbol), false,
        )
        initializer.parent = irClass
        val builder = DeclarationIrBuilder(context, initializer.symbol)
        val body = context.irFactory.createBlockBody(UNDEFINED_OFFSET, UNDEFINED_OFFSET)
        body.statements.addAll(fieldChecks(builder, propertyParams, thisReceiver))
        initializer.body = body
        val lastProperty = irClass.declarations.indexOfLast { decl -> propertyParams.any { it.property === decl } }
        irClass.declarations.add(lastProperty + 1, initializer)
    }

    private fun appendFieldChecks(constructor: IrConstructor, propertyParams: List<ParameterConstraints>, thisReceiver: IrValueParameter) {
        val body = constructor.body as? IrBlockBody ?: return
        val builder = DeclarationIrBuilder(context, constructor.symbol)
        body.statements.addAll(fieldChecks(builder, propertyParams, thisReceiver))
    }

    private fun fieldChecks(builder: IrBuilderWithScope, propertyParams: List<ParameterConstraints>, thisReceiver: IrValueParameter): List<IrStatement> =
        propertyParams.flatMap { entry ->
            val field = entry.property?.backingField ?: return@flatMap emptyList()
            entry.constraints.mapNotNull { constraint ->
                checkCall(builder, entry, builder.irGetField(builder.irGet(thisReceiver), field), field.type, constraint)
            }
        }

    private fun checkCall(
        builder: IrBuilderWithScope,
        entry: ParameterConstraints,
        value: IrExpression,
        valueType: IrType,
        constraint: Constraint,
    ): IrExpression? {
        val property = entry.parameter.name.asString()
        return when (constraint) {
            is RangeConstraint -> {
                val function = runtimeFunction("checkRange", valueType) ?: return null
                builder.irCall(function).apply {
                    arguments[0] = builder.irString(displayName)
                    arguments[1] = builder.irString(property)
                    arguments[2] = builder.irString(constraint.message)
                    arguments[3] = value
                    arguments[4] = builder.numericConstant(constraint.kind, constraint.min ?: constraint.kind.defaultMin())
                    arguments[5] = builder.numericConstant(constraint.kind, constraint.max ?: constraint.kind.defaultMax())
                }
            }

            is PatternConstraint -> {
                val function = runtimeFunction("checkPattern", valueType) ?: return null
                builder.irCall(function).apply {
                    arguments[0] = builder.irString(displayName)
                    arguments[1] = builder.irString(property)
                    arguments[2] = builder.irString(constraint.message)
                    arguments[3] = value
                    arguments[4] = builder.irString(constraint.regex)
                }
            }

            is DistinctConstraint -> {
                val function = runtimeFunction("checkDistinct", valueType) ?: return null
                val varargParameter = function.owner.parameters.last()
                val elements = constraint.values.map { builder.constantFor(constraint.kind, it) }
                builder.irCall(function).apply {
                    arguments[0] = builder.irString(displayName)
                    arguments[1] = builder.irString(property)
                    arguments[2] = builder.irString(constraint.message)
                    arguments[3] = value
                    arguments[4] = IrVarargImpl(
                        builder.startOffset, builder.endOffset, varargParameter.type, varargParameter.varargElementType!!, elements,
                    )
                }
            }
        }
    }

    /** Finds the runtime overload whose `value` parameter matches [valueType] (exact nullability first). */
    private fun runtimeFunction(name: String, valueType: IrType): IrSimpleFunctionSymbol? {
        val candidates = finder.findFunctions(CallableId(FqName(RUNTIME_PACKAGE), Name.identifier(name)))
            .filter { it.owner.parameters.getOrNull(3)?.type?.classOrNull == valueType.classOrNull }
        return candidates.firstOrNull { it.owner.parameters[3].type.isMarkedNullable() == valueType.isMarkedNullable() }
            ?: candidates.firstOrNull { it.owner.parameters[3].type.isMarkedNullable() }
    }

    private fun IrBuilderWithScope.constantFor(kind: NumericKind?, value: Any?): IrExpression =
        if (kind == null) irString(value as String) else numericConstant(kind, value ?: kind.defaultMin())

    private fun IrBuilderWithScope.numericConstant(kind: NumericKind, value: Any): IrExpression = when (kind) {
        NumericKind.INT -> irInt(value as Int)
        NumericKind.LONG -> irLong(value as Long)
        NumericKind.DOUBLE -> IrConstImpl.double(startOffset, endOffset, builtIns.doubleType, value as Double)
        NumericKind.FLOAT -> IrConstImpl.float(startOffset, endOffset, builtIns.floatType, value as Float)
        NumericKind.SHORT -> irShort(value as Short)
        NumericKind.BYTE -> irByte(value as Byte)
    }
}

private const val UNDEFINED_OFFSET = -1
