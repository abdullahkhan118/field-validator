package io.github.abdullahkhan118.fieldvalidator.compilerplugin.gradle

import org.gradle.api.provider.Property

/**
 * Per-module settings: `fieldValidator { ... }` in a module's `build.gradle.kts`.
 *
 * Every setting has a Gradle property counterpart. Set the property in the root `gradle.properties` (or with `-P`) to
 * apply it to all modules, in a module's own `gradle.properties` to apply it to that module, and override it for one
 * module with this block, which always wins.
 */
abstract class FieldValidatorExtension {

    /**
     * Every constraint annotation must have a non-blank `message`; a missing one is a compile error at the annotation.
     * For teams that want every user-facing text written (and translated) deliberately. Default: the
     * `fieldvalidator.requireMessages` Gradle property, else `false`.
     */
    abstract val requireMessages: Property<Boolean>

    /**
     * Run every check of an object (or function call, or assignment) and throw one `ValidationException` holding all
     * violations, instead of stopping at the first. Useful for forms and APIs that report every problem at once.
     * Default: the `fieldvalidator.collectAllViolations` Gradle property, else `false` (fail-fast).
     */
    abstract val collectAllViolations: Property<Boolean>

    /**
     * Generate boundary tests (with `kotlin.test`) for the module's constrained classes into
     * `build/generated/field-validator/tests` and run them with the module's tests: on and just past every bound,
     * expecting success or `ValidationException`. Default: the `fieldvalidator.generateTests` Gradle property, else `false`.
     */
    abstract val generateTests: Property<Boolean>

    companion object {
        const val NAME = "fieldValidator"
        const val REQUIRE_MESSAGES_PROPERTY = "fieldvalidator.requireMessages"
        const val COLLECT_ALL_PROPERTY = "fieldvalidator.collectAllViolations"
        const val GENERATE_TESTS_PROPERTY = "fieldvalidator.generateTests"
    }
}
