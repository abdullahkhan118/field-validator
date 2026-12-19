package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irGetField
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irSetField
import org.jetbrains.kotlin.ir.expressions.impl.IrThrowImpl
import org.jetbrains.kotlin.ir.builders.irTry
import org.jetbrains.kotlin.ir.builders.declarations.buildVariable
import org.jetbrains.kotlin.ir.expressions.impl.IrCatchImpl
import org.jetbrains.kotlin.ir.types.defaultType
import org.jetbrains.kotlin.name.ClassId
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
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.builders.declarations.addFunction
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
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
import org.jetbrains.kotlin.ir.util.dumpKotlinLike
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
class ValidatedIrGenerationExtension(
    dumpDirectory: String? = null,
    private val collectAll: Boolean = false,
    testsDirectory: String? = null,
) : IrGenerationExtension {

    private val dumper = dumpDirectory?.let { GeneratedCodeDumper(java.io.File(it)) }
    private val tests = testsDirectory?.let { TestCaseGenerator(java.io.File(it)) }

    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        moduleFragment.files.forEach { file ->
            file.acceptChildrenVoid(object : IrVisitorVoid() {
                override fun visitElement(element: org.jetbrains.kotlin.ir.IrElement) {
                    element.acceptChildrenVoid(this)
                }

                override fun visitClass(declaration: IrClass) {
                    declaration.acceptChildrenVoid(this)
                    // Generated from the class as written, before the plugin adds its own members.
                    tests?.generate(declaration, file)
                    ClassProcessor(declaration, file, pluginContext, dumper, collectAll).process()
                }

                override fun visitFunction(declaration: IrFunction) {
                    // Local functions and classes declared inside the body are visited first.
                    declaration.acceptChildrenVoid(this)
                    FunctionProcessor(declaration, file, pluginContext, dumper, collectAll).process()
                }
            })
        }
    }
}

/** A constrained value of a class: a constructor parameter, the property it declares, or a body property. */
private class ParameterConstraints(
    val name: String,
    /** The constructor parameter, or `null` for a property declared in the class body. */
    val parameter: IrValueParameter?,
    /** The property holding the value, or `null` for a plain (non-property) constructor parameter. */
    val property: IrProperty?,
    val constraints: List<DecodedConstraint>,
    /** Constraints on the elements, keys or values of the value (`List<@Email String>`). */
    val elements: List<ElementConstraints> = emptyList(),
)

/**
 * Generates, inside the constrained class itself, private methods that hold the checks and `init` blocks
 * that call them:
 *
 * ```kotlin
 * class User(@Range(min = 18) val age: Int) {
 *     private fun validate() { checkRange("User", "age", "", this.age, 18, ...) }
 *     init { this.validate() }          // right after the constructor properties
 *     // properties declared in the body: another private method + an init block at the end of the class
 * }
 * ```
 *
 * Nothing outside the class can call these methods. `var` properties are also checked in their setters.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private class ClassProcessor(
    private val irClass: IrClass,
    private val file: IrFile,
    private val context: IrPluginContext,
    private val dumper: GeneratedCodeDumper?,
    collectAll: Boolean,
) {
    /** Set when this class got generated code, so it is listed in the dump. */
    private var modified = false

    private val emitter = CheckEmitter(context, file, collectAll)

    private val displayName: String =
        generateSequence(irClass) { it.parentClassOrNull }.toList().asReversed().joinToString(".") { it.name.asString() }

    /** What this processor added, for the generated-code view (only collected when the dump is enabled). */
    private val view: ClassView? = dumper?.let {
        ClassView(file.packageFqName.asString(), displayName, irClass.name.asString(), file.fileEntry.name.substringAfterLast('/'))
    }

    fun process() {
        if (irClass.kind == ClassKind.INTERFACE || irClass.kind == ClassKind.ANNOTATION_CLASS) return
        generateChecks()
        fillUnusedGeneratedFunctions()
        if (modified && view != null) dumper?.dump(irClass, view)
    }

    private fun generateChecks() {
        val thisReceiver = irClass.thisReceiver ?: return
        val primary = irClass.primaryConstructor
        val parameters = primary?.let { collectParameters(it) }.orEmpty()
        val bodyValues = collectBodyProperties(excluded = parameters.mapNotNull { it.property }.toSet())
        val rules = collectRules()
        if (parameters.isEmpty() && bodyValues.isEmpty() && rules.isEmpty()) return
        modified = true

        val (propertyParams, plainParams) = parameters.partition { it.property != null }

        // Plain constructor parameters have no field: check them first thing in the constructor.
        if (plainParams.isNotEmpty() && primary != null) insertIntoPrimaryConstructor(primary, plainParams)
        // A `var` is also checked on every later assignment.
        (propertyParams + bodyValues).forEach { insertIntoSetter(it) }
        // With rules, every `var` of the class re-checks them after an assignment (and undoes it on failure).
        if (rules.isNotEmpty()) mutableProperties().forEach { insertRulesIntoSetter(it, rules) }

        val constructorMethod = propertyParams.takeIf { it.isNotEmpty() }
            ?.let { generateValidateFunction(GeneratedNames.constructorMethod(userFunctionNames), it) }
        // A `lateinit` property has no value yet during construction: only its setter checks it.
        val bodyMethod = bodyValues.filter { it.property?.isLateinit != true }.takeIf { it.isNotEmpty() || rules.isNotEmpty() }
            ?.let { generateValidateFunction(GeneratedNames.bodyMethod(userFunctionNames), it, rules) }

        if (constructorMethod != null) {
            val lastConstructorProperty = irClass.declarations.indexOfLast { decl -> propertyParams.any { it.property === decl } }
            insertInitBlock(constructorMethod, thisReceiver, lastConstructorProperty + 1, "right after the constructor properties, before the body initializers")
        }
        if (bodyMethod != null) {
            if (primary != null) {
                insertInitBlock(bodyMethod, thisReceiver, irClass.declarations.size, "at the end of the class, after every property initializer and init block")
            } else {
                // No primary constructor: the secondary constructors assign the fields, so validate at their end.
                irClass.declarations.filterIsInstance<IrConstructor>().filter { it.delegatesToSuper() }
                    .forEach { appendCalls(it, listOf(bodyMethod), thisReceiver) }
            }
        }
        // kotlinx.serialization's decoding constructor, when it already exists (serialization ran first).
        irClass.declarations.filterIsInstance<IrConstructor>().filter { it.isSerializationConstructor() }
            .forEach { appendCalls(it, listOfNotNull(constructorMethod, bodyMethod), thisReceiver) }
    }

    private fun collectParameters(primary: IrConstructor): List<ParameterConstraints> {
        val propertiesByName = irClass.properties.associateBy { it.name }
        return primary.parameters.filter { it.kind == IrParameterKind.Regular }.mapNotNull { parameter ->
            val property = propertiesByName[parameter.name]?.takeIf { it.isInitializedFrom(parameter) }
            val calls: List<IrConstructorCall> =
                parameter.annotations + property?.annotations.orEmpty() + property?.backingField?.annotations.orEmpty()
            val elements = parameter.type.elementConstraints(context.irBuiltIns)
            val constraints = decode(calls).orEmpty()
            if (constraints.isEmpty() && elements.isEmpty()) null else ParameterConstraints(parameter.name.asString(), parameter, property, constraints, elements)
        }
    }

    /** A `@Check` rule: a member function returning Boolean, and its message. */
    private class Rule(val function: IrSimpleFunction, val annotation: IrConstructorCall, val message: String)

    private fun collectRules(): List<Rule> = irClass.declarations.filterIsInstance<IrSimpleFunction>().mapNotNull { function ->
        val annotation = function.annotations.firstOrNull {
            it.type.classFqName?.asString() == "$ANNOTATIONS_PACKAGE.$RULE_ANNOTATION"
        } ?: return@mapNotNull null
        if (function.parameters.any { it.kind == IrParameterKind.Regular || it.kind == IrParameterKind.ExtensionReceiver }) return@mapNotNull null
        Rule(function, annotation, annotation.arguments.getOrNull(0).constantValue() as? String ?: "")
    }

    /** The class's own `var` properties with a backing field and a setter body. */
    private fun mutableProperties(): List<IrProperty> = irClass.properties.filter {
        it.isVar && !it.isFakeOverride && !it.isDelegated && it.backingField != null && it.setter?.body is IrBlockBody
    }.toList()

    private fun ruleChecks(builder: IrBuilderWithScope, rules: List<Rule>, receiver: IrValueParameter): List<IrExpression> =
        rules.map { emitter.rule(builder, displayName, it.function, builder.irGet(receiver), it.message, it.annotation) }

    /**
     * After the setter of [property] assigned the field, re-run the rules; if one fails, restore the old value and
     * rethrow, so the object never holds a combination the rules reject.
     */
    private fun insertRulesIntoSetter(property: IrProperty, rules: List<Rule>) {
        val setter = property.setter ?: return
        val body = setter.body as? IrBlockBody ?: return
        val field = property.backingField ?: return
        val receiver = setter.parameters.firstOrNull { it.kind == IrParameterKind.DispatchReceiver } ?: return
        val builder = DeclarationIrBuilder(context, setter.symbol)
        val old = buildVariable(setter, UNDEFINED_OFFSET, UNDEFINED_OFFSET, IrDeclarationOrigin.DEFINED, Name.identifier("\$old"), field.type)
            .apply { initializer = builder.irGetField(builder.irGet(receiver), field) }
        val exceptionClass = context.finderForSource(file)
            .findClass(ClassId(FqName(RUNTIME_PACKAGE), Name.identifier("ValidationException")))!!
        val caught = buildVariable(setter, UNDEFINED_OFFSET, UNDEFINED_OFFSET, IrDeclarationOrigin.CATCH_PARAMETER, Name.identifier("e"), exceptionClass.defaultType)
        val restore = builder.irBlock {
            +irSetField(irGet(receiver), field, irGet(old))
            +IrThrowImpl(UNDEFINED_OFFSET, UNDEFINED_OFFSET, context.irBuiltIns.nothingType, irGet(caught))
        }
        val checks = builder.irBlock { emitter.group(this, setter, ruleChecks(this, rules, receiver)).forEach { +it } }
        val guarded = builder.irTry(context.irBuiltIns.unitType, checks, listOf(IrCatchImpl(UNDEFINED_OFFSET, UNDEFINED_OFFSET, caught, restore)), null)
        body.statements.add(0, old)
        body.statements.add(guarded)
        setter.origin = IrDeclarationOrigin.DEFINED
        if (view != null) {
            val existing = view.setters.firstOrNull { it.property == property.name.asString() }
                ?: SetterView(property.name.asString(), field.type.dumpKotlinLike(), emptyList()).also { view.setters.add(it) }
            existing.rules += rules.map { emitter.renderRule(displayName, it.function, it.message) }
        }
    }

    /** Properties declared in the class body that carry constraints (and have a field to read). */
    private fun collectBodyProperties(excluded: Set<IrProperty>): List<ParameterConstraints> =
        irClass.properties.filter { it !in excluded && !it.isFakeOverride && !it.isDelegated && it.backingField != null }
            .toList().mapNotNull { property ->
                val calls: List<IrConstructorCall> = property.annotations + property.backingField?.annotations.orEmpty()
                val elements = property.backingField?.type?.elementConstraints(context.irBuiltIns).orEmpty()
                val constraints = decode(calls).orEmpty()
                if (constraints.isEmpty() && elements.isEmpty()) null else ParameterConstraints(property.name.asString(), null, property, constraints, elements)
            }

    private fun decode(calls: List<IrConstructorCall>): List<DecodedConstraint>? =
        calls.distinctBy { it.dedupeKey() }.mapNotNull { it.toConstraint() }.ifEmpty { null }

    private fun IrProperty.isInitializedFrom(parameter: IrValueParameter): Boolean {
        val initializer = backingField?.initializer?.expression as? IrGetValue ?: return false
        return initializer.symbol == parameter.symbol
    }

    private fun IrConstructor.isSerializationConstructor(): Boolean =
        !isPrimary && parameters.lastOrNull()?.type?.classFqName?.asString() ==
            "kotlinx.serialization.internal.SerializationConstructorMarker"

    /** `true` for a constructor whose delegating call goes to the superclass (not to `this(...)`). */
    private fun IrConstructor.delegatesToSuper(): Boolean {
        val call = (body as? IrBlockBody)?.statements?.filterIsInstance<IrDelegatingConstructorCall>()?.firstOrNull() ?: return false
        return call.symbol.owner.parent != irClass
    }

    private fun insertIntoPrimaryConstructor(primary: IrConstructor, plainParams: List<ParameterConstraints>) {
        val body = primary.body as? IrBlockBody ?: return
        val builder = DeclarationIrBuilder(context, primary.symbol)
        val checks = plainParams.flatMap { entry ->
            val parameter = entry.parameter ?: return@flatMap emptyList()
            valueChecks(builder, primary, entry, { builder.irGet(parameter) }, parameter.type)
        }
        val afterSuper = body.statements.indexOfFirst { it is IrDelegatingConstructorCall || it is IrEnumConstructorCall } + 1
        body.statements.addAll(afterSuper, emitter.group(builder, primary, checks))
        view?.primaryConstructorChecks?.addAll(
            plainParams.flatMap { entry ->
                val parameter = entry.parameter ?: return@flatMap emptyList()
                entry.constraints.mapNotNull { render(entry, it, entry.name, parameter.type) } +
                    entry.elements.flatMap { emitter.renderElements(displayName, entry.name, entry.name, it) }
            },
        )
    }

    /** The checks of [entry] on the value [value] reads: its own constraints, then per-element ones. */
    private fun valueChecks(
        builder: IrBuilderWithScope,
        parent: org.jetbrains.kotlin.ir.declarations.IrDeclarationParent,
        entry: ParameterConstraints,
        value: () -> IrExpression,
        valueType: IrType,
    ): List<IrExpression> =
        entry.constraints.mapNotNull { checkCall(builder, entry, value(), valueType, it) } +
            entry.elements.mapNotNull { emitter.elementChecks(builder, parent, displayName, entry.name, value(), it) }

    /**
     * A `var` property: check every later assignment too, at the start of its setter, so the stored value
     * can never become invalid.
     */
    private fun insertIntoSetter(entry: ParameterConstraints) {
        val property = entry.property ?: return
        if (!property.isVar) return
        val setter = property.setter ?: return
        val body = setter.body as? IrBlockBody ?: return
        val valueParameter = setter.parameters.lastOrNull { it.kind == IrParameterKind.Regular } ?: return
        val builder = DeclarationIrBuilder(context, setter.symbol)
        val checks = valueChecks(builder, setter, entry, { builder.irGet(valueParameter) }, valueParameter.type)
        if (checks.isEmpty()) return
        body.statements.addAll(0, emitter.group(builder, setter, checks))
        view?.setters?.add(
            SetterView(
                entry.name, valueParameter.type.dumpKotlinLike(),
                entry.constraints.mapNotNull { render(entry, it, "value", valueParameter.type) } +
                    entry.elements.flatMap { emitter.renderElements(displayName, entry.name, "value", it) },
            ),
        )
        // The JVM backend replaces calls to *default* accessors with direct field access (also inside the
        // declaring class), which would skip our check. A setter that is no longer "default" is kept.
        setter.origin = IrDeclarationOrigin.DEFINED
    }

    /** `private fun $name() { <checks reading the backing fields of this> }` */
    private fun generateValidateFunction(name: String, values: List<ParameterConstraints>, rules: List<Rule> = emptyList()): IrSimpleFunction {
        // Declared by the FIR extension (like kotlinx.serialization does); add it here only if FIR did not.
        val declaredInFir = generatedFunction(name)
        val function = declaredInFir
            ?: irClass.addFunction(name, context.irBuiltIns.unitType, visibility = DescriptorVisibilities.PRIVATE)
        view?.methods?.add(
            MethodView(
                name,
                declaredInFir != null,
                values.flatMap { entry ->
                    val field = entry.property?.backingField ?: return@flatMap emptyList()
                    entry.constraints.mapNotNull { render(entry, it, "this.${entry.name}", field.type) } +
                        entry.elements.flatMap { emitter.renderElements(displayName, entry.name, "this.${entry.name}", it) }
                } + rules.map { emitter.renderRule(displayName, it.function, it.message) },
            ),
        )
        val receiver = function.parameters.first { it.kind == IrParameterKind.DispatchReceiver }
        val builder = DeclarationIrBuilder(context, function.symbol)
        val body = context.irFactory.createBlockBody(UNDEFINED_OFFSET, UNDEFINED_OFFSET)
        body.statements.addAll(emitter.group(builder, function, fieldChecks(builder, function, values, receiver) + ruleChecks(builder, rules, receiver)))
        function.body = body
        return function
    }

    /** Parameterless functions the class declares itself (same rule as the FIR declaration generator). */
    private val userFunctionNames: Set<String> by lazy {
        irClass.declarations.filterIsInstance<IrSimpleFunction>()
            .filter { !it.isGeneratedByUs() && it.origin == IrDeclarationOrigin.DEFINED }
            .filter { function -> function.parameters.none { it.kind == IrParameterKind.Regular } }
            .map { it.name.asString() }
            .toSet()
    }

    private fun IrSimpleFunction.isGeneratedByUs(): Boolean =
        (origin as? IrDeclarationOrigin.GeneratedByPlugin)?.pluginKey == FieldValidatorKey

    private fun generatedFunction(name: String): IrSimpleFunction? =
        irClass.declarations.filterIsInstance<IrSimpleFunction>().firstOrNull { it.name.asString() == name && it.isGeneratedByUs() }

    /** Every method FIR declared needs a body, even if no check ended up in it. */
    private fun fillUnusedGeneratedFunctions() {
        irClass.declarations.filterIsInstance<IrSimpleFunction>()
            .filter { it.isGeneratedByUs() && it.body == null }
            .forEach { it.body = context.irFactory.createBlockBody(UNDEFINED_OFFSET, UNDEFINED_OFFSET) }
    }

    private fun insertInitBlock(method: IrSimpleFunction, thisReceiver: IrValueParameter, index: Int, position: String) {
        view?.initBlocks?.add(InitView(method.name.asString(), position))
        val initializer = context.irFactory.createAnonymousInitializer(
            UNDEFINED_OFFSET, UNDEFINED_OFFSET, IrDeclarationOrigin.DEFINED, IrAnonymousInitializerSymbolImpl(irClass.symbol), false,
        )
        initializer.parent = irClass
        val builder = DeclarationIrBuilder(context, initializer.symbol)
        val body = context.irFactory.createBlockBody(UNDEFINED_OFFSET, UNDEFINED_OFFSET)
        body.statements.add(callMethod(builder, method, thisReceiver))
        initializer.body = body
        irClass.declarations.add(index.coerceAtMost(irClass.declarations.size), initializer)
    }

    private fun appendCalls(constructor: IrConstructor, methods: List<IrSimpleFunction>, thisReceiver: IrValueParameter) {
        val body = constructor.body as? IrBlockBody ?: return
        if (methods.isNotEmpty()) {
            val description = if (constructor.isSerializationConstructor()) {
                "the kotlinx.serialization decoding constructor"
            } else {
                "constructor(" + constructor.parameters.filter { it.kind == IrParameterKind.Regular }
                    .joinToString { "${it.name.asString()}: ${it.type.dumpKotlinLike()}" } + ")"
            }
            view?.constructorCalls?.add(ConstructorCallView(description, methods.map { it.name.asString() }))
        }
        val builder = DeclarationIrBuilder(context, constructor.symbol)
        methods.forEach { body.statements.add(callMethod(builder, it, thisReceiver)) }
    }

    private fun callMethod(builder: IrBuilderWithScope, method: IrSimpleFunction, thisReceiver: IrValueParameter): IrExpression =
        builder.irCall(method.symbol).apply { arguments[0] = builder.irGet(thisReceiver) }

    private fun fieldChecks(
        builder: IrBuilderWithScope,
        parent: org.jetbrains.kotlin.ir.declarations.IrDeclarationParent,
        values: List<ParameterConstraints>,
        thisReceiver: IrValueParameter,
    ): List<IrExpression> =
        values.flatMap { entry ->
            val field = entry.property?.backingField ?: return@flatMap emptyList()
            valueChecks(builder, parent, entry, { builder.irGetField(builder.irGet(thisReceiver), field) }, field.type)
        }

    private fun checkCall(
        builder: IrBuilderWithScope,
        entry: ParameterConstraints,
        value: IrExpression,
        valueType: IrType,
        constraint: DecodedConstraint,
    ): IrExpression? = emitter.call(builder, displayName, entry.name, value, valueType, constraint)

    private fun render(entry: ParameterConstraints, constraint: DecodedConstraint, valueText: String, valueType: IrType): String? =
        emitter.render(displayName, entry.name, valueText, valueType, constraint)
}

/**
 * Checks the constraints on the parameters of an ordinary function or secondary constructor right at
 * its entry, so an invalid argument can never run any of the body. The primary constructor is handled
 * by [ClassProcessor]; generated functions (`copy()`, serializers, ...) are skipped.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private class FunctionProcessor(
    private val function: IrFunction,
    private val file: IrFile,
    private val context: IrPluginContext,
    private val dumper: GeneratedCodeDumper?,
    collectAll: Boolean,
) {
    private val emitter = CheckEmitter(context, file, collectAll)

    fun process() {
        if (function.origin != IrDeclarationOrigin.DEFINED && function.origin != IrDeclarationOrigin.LOCAL_FUNCTION) return
        if (function is IrConstructor && function.isPrimary) return
        val body = function.body as? IrBlockBody ?: return
        val builder = DeclarationIrBuilder(context, function.symbol)
        val owner = ownerName()
        val checks = function.parameters.filter { it.kind == IrParameterKind.Regular }.flatMap { parameter ->
            parameter.annotations.distinctBy { it.dedupeKey() }.mapNotNull { it.toConstraint() }.mapNotNull { constraint ->
                emitter.call(builder, owner, parameter.name.asString(), builder.irGet(parameter), parameter.type, constraint)
            } + parameter.type.elementConstraints(context.irBuiltIns).mapNotNull {
                emitter.elementChecks(builder, function, owner, parameter.name.asString(), builder.irGet(parameter), it)
            }
        }
        if (checks.isEmpty()) return
        val index = if (function is IrConstructor) {
            body.statements.indexOfFirst { it is IrDelegatingConstructorCall || it is IrEnumConstructorCall } + 1
        } else {
            0
        }
        body.statements.addAll(index, emitter.group(builder, function, checks))
        if (dumper != null) dumper.dump(file, functionView(owner))
    }

    private fun functionView(owner: String): FunctionView {
        val parameters = function.parameters.filter { it.kind == IrParameterKind.Regular }
        val signature = parameters.joinToString { "${it.name.asString()}: ${it.type.dumpKotlinLike()}" }
        val checks = parameters.flatMap { parameter ->
            parameter.annotations.distinctBy { it.dedupeKey() }.mapNotNull { it.toConstraint() }.mapNotNull { constraint ->
                emitter.render(owner, parameter.name.asString(), parameter.name.asString(), parameter.type, constraint)
            } + parameter.type.elementConstraints(context.irBuiltIns).flatMap {
                emitter.renderElements(owner, parameter.name.asString(), parameter.name.asString(), it)
            }
        }
        return if (function is IrConstructor) {
            FunctionView("constructor $owner($signature)", null, checks)
        } else {
            FunctionView(owner, "fun ${function.name.asString()}($signature): ${function.returnType.dumpKotlinLike()}", checks)
        }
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
