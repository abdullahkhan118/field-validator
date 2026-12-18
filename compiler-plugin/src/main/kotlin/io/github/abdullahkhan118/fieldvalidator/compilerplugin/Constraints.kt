package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrConstantArray
import org.jetbrains.kotlin.ir.expressions.IrConstantPrimitive
import org.jetbrains.kotlin.ir.expressions.IrConstructorCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrVararg
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.classFqName

/**
 * One constraint annotation use, decoded from IR. [startOffset] / [endOffset] locate the annotation in the source,
 * so the code generated for it reports that line in stack traces and the debugger.
 */
internal class DecodedConstraint(
    val spec: ConstraintSpec,
    val values: AnnotationValues,
    val startOffset: Int,
    val endOffset: Int,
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

/** Decodes a field-validator annotation, or returns `null` if this call is some other annotation. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrConstructorCall.toConstraint(): DecodedConstraint? {
    val fqName = type.classFqName ?: return null
    if (fqName.parent().asString() != ANNOTATIONS_PACKAGE) return null
    val spec = ConstraintSpecs.byName[fqName.shortName().asString()] ?: return null
    val values = symbol.owner.parameters.mapIndexed { index, parameter ->
        parameter.name.asString() to arguments.getOrNull(index).constantValue()
    }.toMap()
    return DecodedConstraint(spec, AnnotationValues(values), startOffset, endOffset)
}
