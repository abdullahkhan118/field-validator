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
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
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
import org.jetbrains.kotlin.ir.util.isSubtypeOfClass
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

                override fun visitFunction(declaration: IrFunction) {
                    // Local functions and classes declared inside the body are visited first.
                    declaration.acceptChildrenVoid(this)
                    FunctionProcessor(declaration, file, pluginContext).process()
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
    val constraints: List<DecodedConstraint>,
)

@OptIn(UnsafeDuringIrConstructionAPI::class)
private class ClassProcessor(
    private val irClass: IrClass,
    file: IrFile,
    private val context: IrPluginContext,
) {
    private val emitter = CheckEmitter(context, file)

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
            propertyParams.forEach { insertIntoSetter(it) }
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

    /**
     * A `var` declared by a constructor parameter: check every later assignment too, at the start of its
     * setter, so the stored value can never become invalid.
     */
    private fun insertIntoSetter(entry: ParameterConstraints) {
        val property = entry.property ?: return
        if (!property.isVar) return
        val setter = property.setter ?: return
        val body = setter.body as? IrBlockBody ?: return
        val valueParameter = setter.parameters.lastOrNull { it.kind == IrParameterKind.Regular } ?: return
        val builder = DeclarationIrBuilder(context, setter.symbol)
        val checks = entry.constraints.mapNotNull { constraint ->
            checkCall(builder, entry, builder.irGet(valueParameter), valueParameter.type, constraint)
        }
        if (checks.isEmpty()) return
        body.statements.addAll(0, checks)
        // The JVM backend replaces calls to *default* accessors with direct field access (also inside the
        // declaring class), which would skip our check. A setter that is no longer "default" is kept.
        setter.origin = IrDeclarationOrigin.DEFINED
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
        constraint: DecodedConstraint,
    ): IrExpression? = emitter.call(builder, displayName, entry.parameter.name.asString(), value, valueType, constraint)
}

/**
 * Checks the constraints on the parameters of an ordinary function or secondary constructor right at
 * its entry, so an invalid argument can never run any of the body. The primary constructor is handled
 * by [ClassProcessor]; generated functions (`copy()`, serializers, ...) are skipped.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private class FunctionProcessor(
    private val function: IrFunction,
    file: IrFile,
    private val context: IrPluginContext,
) {
    private val emitter = CheckEmitter(context, file)

    fun process() {
        if (function.origin != IrDeclarationOrigin.DEFINED && function.origin != IrDeclarationOrigin.LOCAL_FUNCTION) return
        if (function is IrConstructor && function.isPrimary) return
        val body = function.body as? IrBlockBody ?: return
        val builder = DeclarationIrBuilder(context, function.symbol)
        val owner = ownerName()
        val checks = function.parameters.filter { it.kind == IrParameterKind.Regular }.flatMap { parameter ->
            parameter.annotations.distinctBy { it.dedupeKey() }.mapNotNull { it.toConstraint() }.mapNotNull { constraint ->
                emitter.call(builder, owner, parameter.name.asString(), builder.irGet(parameter), parameter.type, constraint)
            }
        }
        if (checks.isEmpty()) return
        val index = if (function is IrConstructor) {
            body.statements.indexOfFirst { it is IrDelegatingConstructorCall || it is IrEnumConstructorCall } + 1
        } else {
            0
        }
        body.statements.addAll(index, checks)
    }

    /** `Class` for a constructor, `Class.function` for a member, `function` for a top-level or local function. */
    private fun ownerName(): String {
        val enclosingClass = generateSequence(function.parent) { (it as? IrDeclaration)?.parent }
            .firstOrNull { it is IrClass } as? IrClass
        val className = enclosingClass?.let {
            generateSequence(it) { c -> c.parentClassOrNull }.toList().asReversed().joinToString(".") { c -> c.name.asString() }
        }
        return when {
            function is IrConstructor -> className ?: function.name.asString()
            className != null && function.parent is IrClass -> "$className.${function.name.asString()}"
            else -> function.name.asString()
        }
    }
}

private const val UNDEFINED_OFFSET = -1
