// The demo passes invalid values on purpose to show the exceptions.
@file:Suppress("CONSTANT_VIOLATES_CONSTRAINT")

package io.github.abdullahkhan118.fieldvalidator.sample

import io.github.abdullahkhan118.fieldvalidator.annotations.DecimalRange
import io.github.abdullahkhan118.fieldvalidator.annotations.OneOf
import io.github.abdullahkhan118.fieldvalidator.annotations.Range
import io.github.abdullahkhan118.fieldvalidator.runtime.ValidationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

data class NumericSample(
    @Range(min = 0L, max = 1_000_000L)
    @OneOf(integers = [10L, 20L, 30L])
    val population: Long,

    @DecimalRange(min = 0.0, max = 1.0)
    val ratio: Double,

    @DecimalRange(min = 0.0, max = 100.0)
    val percent: Float,

    @Range(min = 0, max = 100)
    val score: Short,

    @Range(min = 0, max = 10)
    @OneOf(integers = [1, 2, 3])
    val level: Byte,
)

class NumericConstraintsTest {

    @Test
    fun `valid values construct without throwing`() {
        NumericSample(population = 20L, ratio = 0.5, percent = 50f, score = 80, level = 2)
    }

    @Test
    fun `long OneOf integers reject values outside the allowed set`() {
        val exception = assertThrows(ValidationException::class.java) {
            NumericSample(population = 15L, ratio = 0.5, percent = 50f, score = 80, level = 2)
        }
        assertEquals("population", exception.result.errors.single().field)
    }

    @Test
    fun `byte range rejects out-of-range values`() {
        val exception = assertThrows(ValidationException::class.java) {
            NumericSample(population = 20L, ratio = 0.5, percent = 50f, score = 80, level = 20)
        }
        assertEquals("level", exception.result.errors.single().field)
    }
}
