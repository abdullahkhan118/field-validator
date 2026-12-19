package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrConstantArray
import org.jetbrains.kotlin.ir.expressions.IrConstantPrimitive
import org.jetbrains.kotlin.ir.expressions.IrConstructorCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrVararg
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.IrBuiltIns
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.expressions.IrClassReference
import org.jetbrains.kotlin.ir.symbols.IrClassSymbol
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.IrTypeProjection
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.util.isSubtypeOfClass

/**
 * One constraint annotation use, decoded from IR. [startOffset] / [endOffset] locate the annotation in the source,
 * so the code generated for it reports that line in stack traces and the debugger.
 */
internal class DecodedConstraint(
    val spec: ConstraintSpec,
    val values: AnnotationValues,
    val startOffset: Int,
    val endOffset: Int,
    /** For a custom `@Constraint`: the validator object. */
    val validator: IrClassSymbol? = null,
)

/** Decodes a constant annotation argument (a literal, or an array literal of literals). */
internal fun IrExpression?.constantValue(): Any? = when (this) {
    null -> null
    is IrConst -> value
    is IrConstantPrimitive -> value.value
    is IrVararg -> elements.map { (it as? IrExpression).constantValue() }
    is IrConstantArray -> elements.map { it.constantValue() }
    else -> null
}

/** A stable key used to drop the duplicate copy K2 mirrors from a parameter onto its property. */
internal fun IrConstructorCall.dedupeKey(): Pair<String?, List<Any?>> =
    type.classFqName?.asString() to arguments.map { it.constantValue() }

/** Decodes a field-validator annotation (built-in or custom), or returns `null` if this call is some other annotation. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrConstructorCall.toConstraint(): DecodedConstraint? {
    val fqName = type.classFqName ?: return null
    val values = AnnotationValues(
        symbol.owner.parameters.mapIndexed { index, parameter ->
            parameter.name.asString() to arguments.getOrNull(index).constantValue()
        }.toMap(),
    )
    if (fqName.parent().asString() == ANNOTATIONS_PACKAGE) {
        val spec = ConstraintSpecs.byName[fqName.shortName().asString()] ?: return null
        return DecodedConstraint(spec, values, startOffset, endOffset)
    }
    val validator = customValidator() ?: return null
    return DecodedConstraint(ConstraintSpecs.custom(fqName.shortName().asString()), values, startOffset, endOffset, validator)
}

/** The `validatedBy` object of the `@Constraint` meta-annotation on this annotation's class, if any. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrConstructorCall.customValidator(): IrClassSymbol? {
    val annotationClass = symbol.owner.parent as? IrClass ?: return null
    val meta = annotationClass.annotations.firstOrNull { it.type.classFqName?.asString() == CONSTRAINT_META_ANNOTATION } ?: return null
    return (meta.arguments.getOrNull(0) as? IrClassReference)?.classType?.classOrNull
}

/** Per-element constraints of a container (`List<@Email String>`): [kind] as in the runtime's `ConstraintElements`. */
internal class ElementConstraints(val kind: Int, val elementType: IrType, val constraints: List<DecodedConstraint>)

internal const val ELEMENTS = 0
internal const val KEYS = 1
internal const val VALUES = 2

/** The constraints written on the type arguments of this container type (one level deep). */
internal fun IrType.elementConstraints(builtIns: IrBuiltIns): List<ElementConstraints> {
    val simple = this as? IrSimpleType ?: return emptyList()
    val arguments = simple.arguments.map { (it as? IrTypeProjection)?.type }
    fun decode(kind: Int, type: IrType?): ElementConstraints? {
        type ?: return null
        val constraints = type.annotations.distinctBy { it.dedupeKey() }.mapNotNull { it.toConstraint() }
        return if (constraints.isEmpty()) null else ElementConstraints(kind, type, constraints)
    }
    val isMap = classOrNull == builtIns.mapClass || isSubtypeOfClass(builtIns.mapClass)
    val isElements = classFqName?.asString() == "kotlin.Array" || classOrNull == builtIns.iterableClass || isSubtypeOfClass(builtIns.iterableClass)
    return when {
        isMap -> listOfNotNull(decode(KEYS, arguments.getOrNull(0)), decode(VALUES, arguments.getOrNull(1)))
        isElements -> listOfNotNull(decode(ELEMENTS, arguments.getOrNull(0)))
        else -> emptyList()
    }
}
