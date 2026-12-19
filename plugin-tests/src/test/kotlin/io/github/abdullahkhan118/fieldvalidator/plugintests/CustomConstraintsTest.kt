package io.github.abdullahkhan118.fieldvalidator.plugintests

import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertValid
import io.github.abdullahkhan118.fieldvalidator.plugintests.Harness.assertViolation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** User-defined constraints: an annotation meta-annotated with `@Constraint` and a validator object. */
class CustomConstraintsTest {

    private val even = """
        @Constraint(validatedBy = EvenValidator::class)
        @Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
        annotation class Even(val message: String = "")

        object EvenValidator : ConstraintValidator<Int> {
            override val defaultMessage = "must be even"
            override fun isValid(value: Int) = value % 2 == 0
        }

        @Constraint(validatedBy = SlugValidator::class)
        annotation class Slug

        object SlugValidator : ConstraintValidator<CharSequence> {
            override val defaultMessage = "must be a slug"
            override fun isValid(value: CharSequence) = value.all { it.isLowerCase() || it.isDigit() || it == '-' }
        }
    """.trimIndent()

    @Test
    fun `custom constraints run everywhere built-in ones do`() {
        val result = Harness.compileOk(
            even + "\n" + """
            class Pair(@Even val size: Int, @Slug val name: String?, val all: List<@Even Int> = emptyList()) {
                @Even var later: Int = 2
            }
            fun half(@Even(message = "give me an even number") n: Int) = n / 2
            fun ok() = Pair(2, "a-1", listOf(4))
            fun odd() = Pair(3, null)
            fun badSlug() = Pair(2, "Not A Slug")
            fun badElement() = Pair(2, null, listOf(2, 5))
            fun badSet() { Pair(2, null).later = 1 }
            fun badCall() = half(1)
            """.trimIndent(),
        )
        result.assertValid("ok")
        assertEquals("Pair.size: must be even", result.assertViolation("odd").message)
        assertEquals("Pair.name: must be a slug", result.assertViolation("badSlug").message)
        assertEquals("Pair.all[1]: must be even", result.assertViolation("badElement").message)
        assertEquals("Pair.later: must be even", result.assertViolation("badSet").message)
        assertEquals("half.n: give me an even number", result.assertViolation("badCall").message)
    }

    @Test
    fun `the validator must be an object and accept the annotated type`() {
        Harness.assertCompileError(even + "\nclass A(@Even val s: String)", "@Even is validated by EvenValidator, which accepts Int, but the annotated type is different")
        Harness.assertCompileError(
            """
            @Constraint(validatedBy = NotAnObject::class)
            annotation class Odd
            class NotAnObject : ConstraintValidator<Int> {
                override val defaultMessage = "must be odd"
                override fun isValid(value: Int) = value % 2 == 1
            }
            class A(@Odd val n: Int)
            """.trimIndent(),
            "The validator of @Odd, NotAnObject, must be an object",
        )
    }
}
