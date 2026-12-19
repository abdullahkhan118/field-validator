package io.github.abdullahkhan118.fieldvalidator.annotations

/** The annotated `Boolean` must be `true`. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class AssertTrue(val message: String = "")

/** The annotated `Boolean` must be `false`. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class AssertFalse(val message: String = "")

/*
 * Date and time constraints. Supported types: LocalDate, LocalDateTime, Instant, ZonedDateTime,
 * OffsetDateTime and java.util.Date. "Now" comes from `ValidationClock.clock` in the runtime module
 * (the system clock by default, replaceable in tests). The check happens when the object is
 * constructed (or the function is called), not continuously afterwards.
 */

/** The annotated date/time must be before now. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class Past(val message: String = "")

/** The annotated date/time must be before or equal to now. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class PastOrPresent(val message: String = "")

/** The annotated date/time must be after now. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class Future(val message: String = "")

/** The annotated date/time must be after or equal to now. */
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.SOURCE)
annotation class FutureOrPresent(val message: String = "")
