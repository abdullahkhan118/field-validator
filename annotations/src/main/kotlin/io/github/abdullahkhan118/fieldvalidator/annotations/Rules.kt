package io.github.abdullahkhan118.fieldvalidator.annotations

/**
 * A rule across several properties, written as a member function of the class that returns `true` when the object is
 * valid:
 *
 * ```kotlin
 * class Booking(val start: LocalDate, var end: LocalDate) {
 *     @Check(message = "end must not be before start")
 *     private fun datesInOrder() = !end.isBefore(start)
 * }
 * ```
 *
 * The rule runs after the object is fully constructed (also for `copy()` and JSON decoding) and after every assignment
 * to a `var` of the class; a failed assignment is undone before the exception is thrown, so the object never holds an
 * invalid combination. The failure names the function: `Booking.datesInOrder: end must not be before start`.
 *
 * The function must be a member of a class, take no parameters, return `Boolean` and have a body; anything else is a
 * compile error. It should only read the object's state (it may run several times).
 *
 * @property message replaces the default text (`is not satisfied`)
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.SOURCE)
annotation class Check(val message: String = "")
