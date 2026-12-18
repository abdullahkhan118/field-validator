# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A Kotlin compiler plugin that makes invalid objects impossible. Annotate primary-constructor
parameters with constraint annotations (`@Range`, `@Pattern`, `@Distinct`); the plugin inserts
the checks into the class's own constructor path at compile time. No reflection, no manual
`validate()` call, no KSP. Plan and phase history: `PLAN.md`; design findings: `docs/design-notes.md`.

## Commands

```sh
./gradlew build                      # builds everything, including both included builds, runs all tests
./gradlew :plugin-tests:test         # compiler-plugin tests (kotlin-compile-testing, fast feedback)
./gradlew :sample:test               # end-to-end tests through the real Gradle plugin
./gradlew :sample:run
```

Requires JDK 21 (toolchain) and emits Java 17 bytecode. A fresh clone builds with no
`mavenLocal` step.

## Build layout (important)

```
settings.gradle.kts     pluginManagement { includeBuild("compiler-plugin-gradle") }  + includeBuild("compiler-plugin")
annotations/            the constraint annotations (SOURCE retention)
runtime/                ValidationError/Result/Exception + the check functions the generated code calls
compiler-plugin/        INCLUDED BUILD. FIR checker + IR extension (Kotlin compiler APIs, compileOnly)
compiler-plugin-gradle/ INCLUDED BUILD. Gradle plugin; BuildConfig (generated) holds its coordinates
plugin-tests/           kctfork tests that compile snippets with the plugin and run them
sample/                 consumer using the real Gradle plugin; end-to-end tests
detekt-rules/           detekt rule set (kept; to be repurposed, see PLAN.md post-v0.1.0)
gradle/libs.versions.toml   single version catalog, also imported by the two included builds
```

- The Gradle plugin refers to `compiler-plugin` / `annotations` / `runtime` by Maven coordinates;
  `includeBuild("compiler-plugin")` and the `dependencySubstitution` in `sample/build.gradle.kts`
  map them to local sources. A new consumer project inside this repo needs the same substitution.
- Compiler plugins are version-locked: the Gradle plugin fails the build if the consumer's Kotlin
  major.minor differs from `libs.versions.kotlin`. When bumping Kotlin, re-port the compiler APIs
  (FIR diagnostics, IR builders change between releases) and use a matching kctfork version.
- Kotlin compiler sources for API lookups: `kotlin-compiler-embeddable-<ver>-sources.jar` on Maven Central.

## How the plugin works (`compiler-plugin/.../compilerplugin`)

- `Constraints.kt` decodes annotation `IrConstructorCall`s into `Constraint` objects (by the
  annotation class's fq name; numeric kind comes from the `numeric.<type>` package).
- `ValidatedIrGenerationExtension.kt` finds, per class, the primary-constructor parameters with
  constraints. Annotations are merged from three IR places (parameter, property, backing field)
  and de-duplicated, because K2 mirrors a parameter annotation onto the property.
  - Property parameters: one synthetic `init {}` block (after the ctor-parameter properties)
    reads the backing fields and calls `runtime` check functions. Works for private properties,
    `copy()`, secondary constructors, value classes.
  - Plain parameters: checks inserted right after the delegating super call in the primary ctor.
  - kotlinx.serialization's synthetic decoding constructor: if it already exists when we run,
    the same checks are appended; if we run first, serialization copies our init block. Both
    plugin orders are tested (`SerializationTest`).
- `ValidatedFirCheckers.kt` reports compile errors (FIR) with real source locations.
- Checks call `runtime/.../Checks.kt` (`checkRange` per numeric type, `checkPattern`,
  `checkDistinct`). They are fail-fast, treat `null` as valid, and never put the value in messages.
  `Checks.kt` is a template-expanded file: edit all overloads consistently.

## Adding a new constraint

1. Annotation in `annotations` (SOURCE retention; targets VALUE_PARAMETER, FIELD, PROPERTY).
2. Decode it in `Constraints.kt` (`toConstraint`), add a `Constraint` subclass.
3. Add the runtime check function(s) in `runtime` and emit the call in `ClassProcessor.checkCall`.
4. Add FIR validation (Phase 4 checkers) and tests in `plugin-tests`.
