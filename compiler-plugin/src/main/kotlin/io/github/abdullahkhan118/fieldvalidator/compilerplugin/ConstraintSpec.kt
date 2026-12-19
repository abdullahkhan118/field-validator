package io.github.abdullahkhan118.fieldvalidator.compilerplugin

internal const val ANNOTATIONS_PACKAGE = "io.github.abdullahkhan118.fieldvalidator.annotations"
internal const val RUNTIME_PACKAGE = "io.github.abdullahkhan118.fieldvalidator.runtime"

/** Meta-annotation that turns a user annotation into a constraint. */
internal const val CONSTRAINT_META_ANNOTATION = "$ANNOTATIONS_PACKAGE.Constraint"

/** `@Check`: marks a member function returning `Boolean` as a rule across properties. */
internal const val RULE_ANNOTATION = "Check"

/** What the compiler knows about a property or parameter type, computed separately for FIR and IR. */
internal class TypeFacts(
    /** Fully qualified class name of the (expanded) type, or `null` for type parameters and the like. */
    val fqName: String?,
    val isNullable: Boolean,
    /** `CharSequence` or a subtype. */
    val isText: Boolean,
    /** `Collection` or a subtype. */
    val isCollection: Boolean,
    /** `Map` or a subtype. */
    val isMap: Boolean,
)

private infix fun String?.isIn(set: Set<String>): Boolean = this != null && this in set

private val INTEGRAL_TYPES = setOf("kotlin.Byte", "kotlin.Short", "kotlin.Int", "kotlin.Long", "java.math.BigInteger")
private val DECIMAL_TYPES = setOf("kotlin.Float", "kotlin.Double", "java.math.BigDecimal")
private val ARRAY_TYPES = setOf(
    "kotlin.Array", "kotlin.BooleanArray", "kotlin.ByteArray", "kotlin.CharArray", "kotlin.ShortArray",
    "kotlin.IntArray", "kotlin.LongArray", "kotlin.FloatArray", "kotlin.DoubleArray",
)
private val TEMPORAL_TYPES = setOf(
    "java.time.LocalDate", "java.time.LocalDateTime", "java.time.Instant",
    "java.time.ZonedDateTime", "java.time.OffsetDateTime", "java.util.Date",
)

/** The kinds of type a constraint can be placed on. */
internal enum class TypeCategory(val description: String) {
    INTEGRAL("Byte, Short, Int, Long or BigInteger") {
        override fun accepts(t: TypeFacts) = t.fqName isIn INTEGRAL_TYPES
    },
    DECIMAL("Float, Double or BigDecimal") {
        override fun accepts(t: TypeFacts) = t.fqName isIn DECIMAL_TYPES
    },
    NUMBER("a number (Byte, Short, Int, Long, Float, Double, BigInteger or BigDecimal)") {
        override fun accepts(t: TypeFacts) = t.fqName isIn INTEGRAL_TYPES || t.fqName isIn DECIMAL_TYPES
    },
    DIGITS("Byte, Short, Int, Long, BigInteger or BigDecimal") {
        override fun accepts(t: TypeFacts) = t.fqName isIn INTEGRAL_TYPES || t.fqName == "java.math.BigDecimal"
    },
    TEXT("String or CharSequence") {
        override fun accepts(t: TypeFacts) = t.isText
    },
    SIZED("a String, Collection, Map or array") {
        override fun accepts(t: TypeFacts) = t.isText || t.isCollection || t.isMap || t.fqName isIn ARRAY_TYPES
    },
    BOOLEAN("Boolean") {
        override fun accepts(t: TypeFacts) = t.fqName == "kotlin.Boolean"
    },
    ANY("any type") {
        override fun accepts(t: TypeFacts) = true
    },
    TEMPORAL("LocalDate, LocalDateTime, Instant, ZonedDateTime, OffsetDateTime or java.util.Date") {
        override fun accepts(t: TypeFacts) = t.fqName isIn TEMPORAL_TYPES
    },
    ;

    abstract fun accepts(t: TypeFacts): Boolean
}

/** A constant argument passed to a runtime check function after `(className, property, message, value)`. */
internal sealed interface Arg {
    data class Long(val value: kotlin.Long) : Arg
    data class Int(val value: kotlin.Int) : Arg
    data class Double(val value: kotlin.Double) : Arg
    data class Boolean(val value: kotlin.Boolean) : Arg
    data class Text(val value: String) : Arg
    data class Longs(val values: List<kotlin.Long>) : Arg
    data class Doubles(val values: List<kotlin.Double>) : Arg
    data class Texts(val values: List<String>) : Arg
}

/** The constant arguments of one annotation use; an omitted argument is absent (callers pass the default). */
internal class AnnotationValues(private val map: Map<String, Any?>) {
    fun has(name: String) = map[name] != null
    fun isEmptyList(name: String): Boolean = (map[name] as? List<*>)?.isEmpty() == true
    fun long(name: String, default: Long): Long = (map[name] as? Number)?.toLong() ?: default
    fun int(name: String, default: Int): Int = (map[name] as? Number)?.toInt() ?: default
    fun double(name: String, default: Double): Double = (map[name] as? Number)?.toDouble() ?: default
    fun bool(name: String, default: Boolean): Boolean = map[name] as? Boolean ?: default
    fun text(name: String, default: String = ""): String = map[name] as? String ?: default
    fun longs(name: String): List<Long> = (map[name] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toLong() }
    fun doubles(name: String): List<Double> = (map[name] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toDouble() }
    fun texts(name: String): List<String> = (map[name] as? List<*>).orEmpty().mapNotNull { it as? String }
    val message: String get() = text("message")
}

/**
 * Everything the plugin knows about one constraint annotation: where it may be used, which runtime
 * function implements it, and how its arguments are passed. Shared by the FIR checker (compile errors)
 * and the IR extension (code insertion).
 */
internal class ConstraintSpec(
    val annotation: String,
    private val accepts: TypeCategory,
    /** Name of the overloaded function in the `runtime` package. */
    private val function: String,
    /** For annotations whose accepted type depends on which argument is used (`@OneOf`). */
    private val acceptsFor: ((AnnotationValues) -> TypeCategory)? = null,
    private val functionFor: ((AnnotationValues) -> String)? = null,
    private val labelFor: ((AnnotationValues) -> String)? = null,
    /** `true` for constraints that contradict a nullable type (NotEmpty, NotBlank). */
    val rejectsNullable: Boolean = false,
    /** Returns an error message if the annotation's own arguments are unusable. */
    val validate: (AnnotationValues) -> String? = { null },
    val extras: (AnnotationValues) -> List<Arg> = { emptyList() },
) {
    fun category(values: AnnotationValues): TypeCategory = acceptsFor?.invoke(values) ?: accepts
    fun runtimeFunction(values: AnnotationValues): String = functionFor?.invoke(values) ?: function

    /** How the annotation is written in messages, e.g. `Range` or `OneOf(integers)`. */
    fun label(values: AnnotationValues): String = labelFor?.invoke(values) ?: annotation
}

internal object ConstraintSpecs {
    private fun sign(name: String, mode: Int) =
        ConstraintSpec(name, TypeCategory.NUMBER, "checkSign", extras = { listOf(Arg.Int(mode)) })

    private fun temporal(name: String, mode: Int) =
        ConstraintSpec(name, TypeCategory.TEMPORAL, "checkTemporal", extras = { listOf(Arg.Int(mode)) })

    private val ONE_OF_PARAMETERS = listOf("strings", "integers", "decimals")

    /** Which `@OneOf` parameter was written (the first one if several), or `null` if none. */
    private fun oneOfKind(values: AnnotationValues): String? = ONE_OF_PARAMETERS.firstOrNull { values.has(it) }

    private val all: List<ConstraintSpec> = listOf(
        ConstraintSpec(
            "Range", TypeCategory.INTEGRAL, "checkRange",
            validate = {
                val min = it.long("min", Long.MIN_VALUE)
                val max = it.long("max", Long.MAX_VALUE)
                if (min > max) "@Range min ($min) is greater than max ($max), so no value can satisfy it." else null
            },
            extras = { listOf(Arg.Long(it.long("min", Long.MIN_VALUE)), Arg.Long(it.long("max", Long.MAX_VALUE))) },
        ),
        ConstraintSpec(
            "DecimalRange", TypeCategory.DECIMAL, "checkDecimalRange",
            validate = {
                val min = it.double("min", -Double.MAX_VALUE)
                val max = it.double("max", Double.MAX_VALUE)
                val exclusive = !it.bool("minInclusive", true) || !it.bool("maxInclusive", true)
                when {
                    min > max -> "@DecimalRange min ($min) is greater than max ($max), so no value can satisfy it."
                    min == max && exclusive -> "@DecimalRange min and max are equal ($min) but a bound is exclusive, so no value can satisfy it."
                    else -> null
                }
            },
            extras = {
                listOf(
                    Arg.Double(it.double("min", -Double.MAX_VALUE)), Arg.Double(it.double("max", Double.MAX_VALUE)),
                    Arg.Boolean(it.bool("minInclusive", true)), Arg.Boolean(it.bool("maxInclusive", true)),
                )
            },
        ),
        sign("Positive", 0), sign("PositiveOrZero", 1), sign("Negative", 2), sign("NegativeOrZero", 3), sign("NonZero", 4),
        ConstraintSpec(
            "OneOf", TypeCategory.TEXT, "checkOneOf",
            acceptsFor = {
                when (oneOfKind(it)) {
                    "integers" -> TypeCategory.INTEGRAL
                    "decimals" -> TypeCategory.DECIMAL
                    else -> TypeCategory.TEXT
                }
            },
            functionFor = {
                when (oneOfKind(it)) {
                    "integers" -> "checkOneOfIntegers"
                    "decimals" -> "checkOneOfDecimals"
                    else -> "checkOneOf"
                }
            },
            labelFor = { "OneOf(${oneOfKind(it) ?: "..."})" },
            validate = {
                val given = ONE_OF_PARAMETERS.filter { name -> it.has(name) }
                when {
                    given.size != 1 -> "@OneOf needs exactly one of strings, integers or decimals."
                    it.isEmptyList(given.single()) ->
                        "@OneOf(${given.single()}) needs at least one allowed value, otherwise no value can satisfy it."
                    else -> null
                }
            },
            extras = {
                when (oneOfKind(it)) {
                    "integers" -> listOf(Arg.Longs(it.longs("integers")))
                    "decimals" -> listOf(Arg.Doubles(it.doubles("decimals")))
                    else -> listOf(Arg.Texts(it.texts("strings")))
                }
            },
        ),
        ConstraintSpec(
            "Pattern", TypeCategory.TEXT, "checkPattern",
            validate = {
                try {
                    Regex(it.text("regex")).also { }
                    null
                } catch (e: java.util.regex.PatternSyntaxException) {
                    "Invalid regular expression: ${e.description ?: "invalid pattern"}"
                }
            },
            extras = { listOf(Arg.Text(it.text("regex")), Arg.Boolean(it.bool("ignoreCase", false))) },
        ),
        ConstraintSpec("NotBlank", TypeCategory.TEXT, "checkNotBlank", rejectsNullable = true),
        ConstraintSpec("Email", TypeCategory.TEXT, "checkEmail"),
        ConstraintSpec("NotEmpty", TypeCategory.SIZED, "checkNotEmpty", rejectsNullable = true),
        ConstraintSpec(
            "Size", TypeCategory.SIZED, "checkSize",
            validate = {
                val min = it.int("min", 0)
                val max = it.int("max", Int.MAX_VALUE)
                when {
                    min < 0 -> "@Size min ($min) must not be negative."
                    min > max -> "@Size min ($min) is greater than max ($max), so no value can satisfy it."
                    else -> null
                }
            },
            extras = { listOf(Arg.Int(it.int("min", 0)), Arg.Int(it.int("max", Int.MAX_VALUE))) },
        ),
        ConstraintSpec(
            "FixedSize", TypeCategory.SIZED, "checkSize",
            validate = { if (it.int("value", 0) < 0) "@FixedSize value (${it.int("value", 0)}) must not be negative." else null },
            extras = { listOf(Arg.Int(it.int("value", 0)), Arg.Int(it.int("value", 0))) },
        ),
        ConstraintSpec(
            "Digits", TypeCategory.DIGITS, "checkDigits",
            validate = {
                val integer = it.int("integer", 0)
                val fraction = it.int("fraction", 0)
                when {
                    integer < 0 -> "@Digits integer ($integer) must not be negative."
                    fraction < 0 -> "@Digits fraction ($fraction) must not be negative."
                    else -> null
                }
            },
            extras = { listOf(Arg.Int(it.int("integer", 0)), Arg.Int(it.int("fraction", 0))) },
        ),
        ConstraintSpec("AssertTrue", TypeCategory.BOOLEAN, "checkAssertTrue"),
        ConstraintSpec("AssertFalse", TypeCategory.BOOLEAN, "checkAssertFalse"),
        temporal("Past", 0), temporal("PastOrPresent", 1), temporal("Future", 2), temporal("FutureOrPresent", 3),
    )

    val byName: Map<String, ConstraintSpec> = all.associateBy { it.annotation }

    /** A user annotation meta-annotated with `@Constraint`: any type (FIR checks it against the validator). */
    fun custom(name: String): ConstraintSpec = ConstraintSpec(name, TypeCategory.ANY, "checkCustom")
}
