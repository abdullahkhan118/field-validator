package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrConstantArray
import org.jetbrains.kotlin.ir.expressions.IrConstantPrimitive
import org.jetbrains.kotlin.ir.expressions.IrConstructorCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrVararg
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.classFqName

internal const val ANNOTATIONS_PACKAGE = "io.github.abdullahkhan118.fieldvalidator.annotations"
internal const val RUNTIME_PACKAGE = "io.github.abdullahkhan118.fieldvalidator.runtime"

/** The numeric types a `numeric.<kind>.Range` / `Distinct` annotation can target. */
internal enum class NumericKind(val packageSuffix: String, val typeName: String) {
    INT("int", "Int"),
    LONG("long", "Long"),
    DOUBLE("double", "Double"),
    FLOAT("float", "Float"),
    SHORT("short", "Short"),
    BYTE("byte", "Byte"),
    ;

    /** Converts an annotation argument's constant to this kind's boxed type. */
    fun coerce(value: Any?): Any? = (value as? Number)?.let {
        when (this) {
            INT -> it.toInt()
            LONG -> it.toLong()
            DOUBLE -> it.toDouble()
            FLOAT -> it.toFloat()
            SHORT -> it.toShort()
            BYTE -> it.toByte()
        }
    }

    /** What the annotation's `min` / `max` default to when omitted (matches `annotations`). */
    fun defaultMin(): Any = when (this) {
        INT -> Int.MIN_VALUE
        LONG -> Long.MIN_VALUE
        DOUBLE -> -Double.MAX_VALUE
        FLOAT -> -Float.MAX_VALUE
        SHORT -> Short.MIN_VALUE
        BYTE -> Byte.MIN_VALUE
    }

    fun defaultMax(): Any = when (this) {
        INT -> Int.MAX_VALUE
        LONG -> Long.MAX_VALUE
        DOUBLE -> Double.MAX_VALUE
        FLOAT -> Float.MAX_VALUE
        SHORT -> Short.MAX_VALUE
        BYTE -> Byte.MAX_VALUE
    }

    companion object {
        fun fromPackageSuffix(suffix: String): NumericKind? = entries.firstOrNull { it.packageSuffix == suffix }
    }
}

/** One constraint annotation, decoded from IR. [message] is empty when the default text should be used. */
internal sealed interface Constraint {
    val message: String
}

internal class RangeConstraint(val kind: NumericKind, val min: Any?, val max: Any?, override val message: String) : Constraint

/** [kind] is `null` for the `String` flavour. */
internal class DistinctConstraint(val kind: NumericKind?, val values: List<Any?>, override val message: String) : Constraint

internal class PatternConstraint(val regex: String, override val message: String) : Constraint

/** Decodes a constant annotation argument (a literal, or an array literal of literals). */
internal fun IrExpression?.constantValue(): Any? = when (this) {
    null -> null
    is IrConst -> value
    is IrConstantPrimitive -> value.value
    is IrVararg -> elements.map { (it as? IrExpression).constantValue() }
    is IrConstantArray -> elements.map { it.constantValue() }
    else -> null
}

private fun IrConstructorCall.argument(name: String): IrExpression? {
    val index = symbol.owner.parameters.indexOfFirst { it.name.asString() == name }
    return if (index >= 0) arguments.getOrNull(index) else null
}

/** A stable key used to drop the duplicate copy K2 mirrors from a parameter onto its property. */
internal fun IrConstructorCall.dedupeKey(): Pair<String?, List<Any?>> =
    type.classFqName?.asString() to arguments.map { it.constantValue() }

/** Decodes a field-validator annotation, or returns `null` if this call is some other annotation. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrConstructorCall.toConstraint(): Constraint? {
    val fqName = type.classFqName ?: return null
    val packageName = fqName.parent().asString()
    if (!packageName.startsWith("$ANNOTATIONS_PACKAGE.")) return null
    val group = packageName.removePrefix("$ANNOTATIONS_PACKAGE.")
    val message = argument("message").constantValue() as? String ?: ""
    return when {
        group == "string" && fqName.shortName().asString() == "Pattern" ->
            PatternConstraint(argument("regex").constantValue() as? String ?: return null, message)

        group == "string" && fqName.shortName().asString() == "Distinct" ->
            DistinctConstraint(null, (argument("values").constantValue() as? List<*>).orEmpty(), message)

        group.startsWith("numeric.") -> {
            val kind = NumericKind.fromPackageSuffix(group.removePrefix("numeric.")) ?: return null
            when (fqName.shortName().asString()) {
                "Range" -> RangeConstraint(
                    kind,
                    kind.coerce(argument("min").constantValue()),
                    kind.coerce(argument("max").constantValue()),
                    message,
                )
                "Distinct" -> DistinctConstraint(
                    kind,
                    (argument("values").constantValue() as? List<*>).orEmpty().map { kind.coerce(it) },
                    message,
                )
                else -> null
            }
        }

        else -> null
    }
}
