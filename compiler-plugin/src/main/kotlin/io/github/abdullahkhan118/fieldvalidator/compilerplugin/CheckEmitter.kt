package io.github.abdullahkhan118.fieldvalidator.compilerplugin

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irLong
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.declarations.IrFile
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
internal class CheckEmitter(private val context: IrPluginContext, file: IrFile) {
    private val finder = context.finderForSource(file)
    private val builtIns = context.irBuiltIns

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
    ): IrExpression? {
        val function = runtimeFunction(constraint.spec.runtimeFunction(constraint.values), valueType) ?: return null
        val extras = constraint.spec.extras(constraint.values)
        val lastParameter = function.owner.parameters.last()
        return builder.irCall(function).apply {
            arguments[0] = builder.irString(className)
            arguments[1] = builder.irString(property)
            arguments[2] = builder.irString(constraint.values.message)
            arguments[3] = value
            extras.forEachIndexed { index, extra -> arguments[4 + index] = builder.argument(extra, lastParameter) }
        }
    }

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
