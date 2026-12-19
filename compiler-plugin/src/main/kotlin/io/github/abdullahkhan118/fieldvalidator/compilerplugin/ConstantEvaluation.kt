package io.github.abdullahkhan118.fieldvalidator.compilerplugin

/**
 * Evaluates a constraint against a compile-time constant argument (`User(age = 5)`), so a call that is certain to throw
 * can be reported while typing. Mirrors the runtime checks for the constraints whose outcome a literal decides; returns
 * the reason (the runtime's default message) or `null` when the constant passes or cannot be judged.
 */
internal object ConstantEvaluation {

    private val emailRegex = Regex(
        "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?" +
            "(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$",
    )

    fun violation(spec: ConstraintSpec, values: AnnotationValues, constant: Any?): String? {
        if (constant == null) return null
        return when (spec.annotation) {
            "Range" -> (constant as? Number)?.takeIf { it.isIntegral() }?.toLong()?.let { v ->
                val min = values.long("min", Long.MIN_VALUE)
                val max = values.long("max", Long.MAX_VALUE)
                if (v < min || v > max) rangeMessage(min, max) else null
            }
            "DecimalRange" -> (constant as? Number)?.takeIf { !it.isIntegral() }?.toDouble()?.let { v ->
                val min = values.double("min", -Double.MAX_VALUE)
                val max = values.double("max", Double.MAX_VALUE)
                val aboveMin = if (values.bool("minInclusive", true)) v >= min else v > min
                val belowMax = if (values.bool("maxInclusive", true)) v <= max else v < max
                if (aboveMin && belowMax) null else "must be between $min and $max"
            }
            "Positive" -> sign(constant) { it > 0 }?.let { if (it) null else "must be positive" }
            "PositiveOrZero" -> sign(constant) { it >= 0 }?.let { if (it) null else "must be positive or zero" }
            "Negative" -> sign(constant) { it < 0 }?.let { if (it) null else "must be negative" }
            "NegativeOrZero" -> sign(constant) { it <= 0 }?.let { if (it) null else "must be negative or zero" }
            "NonZero" -> sign(constant) { it != 0.0 }?.let { if (it) null else "must not be zero" }
            "OneOf" -> when {
                values.has("strings") -> (constant as? String)?.let { if (it in values.texts("strings")) null else "must be one of ${values.texts("strings")}" }
                values.has("integers") -> (constant as? Number)?.takeIf { it.isIntegral() }?.toLong()
                    ?.let { if (it in values.longs("integers")) null else "must be one of ${values.longs("integers")}" }
                values.has("decimals") -> (constant as? Number)?.takeIf { !it.isIntegral() }?.toDouble()
                    ?.let { if (it in values.doubles("decimals")) null else "must be one of ${values.doubles("decimals")}" }
                else -> null
            }
            "Pattern" -> (constant as? String)?.let { text ->
                val regex = runCatching {
                    if (values.bool("ignoreCase", false)) Regex(values.text("regex"), RegexOption.IGNORE_CASE) else Regex(values.text("regex"))
                }.getOrNull() ?: return null
                if (regex.matches(text)) null else "does not match pattern '${values.text("regex")}'"
            }
            "NotBlank" -> (constant as? String)?.let { if (it.isBlank()) "must not be blank" else null }
            "Email" -> (constant as? String)?.let { if (emailRegex.matches(it)) null else "must be a valid email address" }
            "NotEmpty" -> (constant as? String)?.let { if (it.isEmpty()) "must not be empty" else null }
            "Size" -> (constant as? String)?.length?.let { length ->
                val min = values.int("min", 0)
                val max = values.int("max", Int.MAX_VALUE)
                if (length < min || length > max) sizeMessage(min, max) else null
            }
            "FixedSize" -> (constant as? String)?.length?.let { if (it != values.int("value", 0)) "length must be exactly ${values.int("value", 0)}" else null }
            "AssertTrue" -> (constant as? Boolean)?.let { if (it) null else "must be true" }
            "AssertFalse" -> (constant as? Boolean)?.let { if (it) "must be false" else null }
            else -> null
        }
    }

    private fun Number.isIntegral() = this is Long || this is Int || this is Short || this is Byte

    private inline fun sign(constant: Any?, ok: (Double) -> Boolean): Boolean? = (constant as? Number)?.toDouble()?.let(ok)

    private fun sizeMessage(min: Int, max: Int): String = when {
        min == max -> "length must be exactly $min"
        max == Int.MAX_VALUE -> "length must be at least $min"
        min == 0 -> "length must be at most $max"
        else -> "length must be in $min..$max"
    }

    private fun rangeMessage(min: Long, max: Long): String = when {
        max == Long.MAX_VALUE -> "must be at least $min"
        min == Long.MIN_VALUE -> "must be at most $max"
        else -> "must be in $min..$max"
    }
}
