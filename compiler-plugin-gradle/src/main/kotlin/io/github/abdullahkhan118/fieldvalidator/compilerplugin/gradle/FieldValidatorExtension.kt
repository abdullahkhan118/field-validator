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

    companion object {
        const val NAME = "fieldValidator"
        const val REQUIRE_MESSAGES_PROPERTY = "fieldvalidator.requireMessages"
    }
}
