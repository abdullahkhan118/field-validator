# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A Kotlin compiler plugin that makes invalid objects impossible. Annotate primary-constructor
parameters with constraint annotations (`@Range`, `@Pattern`, `@OneOf`, ...); the plugin inserts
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
annotations/            the constraint annotations (SOURCE retention). Multiplatform (JVM, JS, Wasm, Native): src/commonMain
runtime/                ValidationError/Result/Exception + the check functions the generated code calls. Multiplatform:
                        commonMain (Checks.kt) + jvmMain (ChecksJvm.kt: BigInteger/BigDecimal, java.time), both generated
sample-multiplatform/   KMP consumer (JVM, JS, Wasm, Native); `:sample-multiplatform:allTests` runs the host's targets
compiler-plugin/        INCLUDED BUILD. FIR checker + IR extension (Kotlin compiler APIs, compileOnly)
  kotlin-2.4/           the same sources built against Kotlin 2.4 -> artifact compiler-plugin-kotlin-2.4
kotlin-2.4-tests/       runs the real Kotlin 2.4 compiler with that jar (kctfork is tied to one Kotlin version)
compiler-plugin-gradle/ INCLUDED BUILD. Gradle plugin; BuildConfig (generated) holds its coordinates
plugin-tests/           kctfork tests that compile snippets with the plugin and run them
sample/                 consumer using the real Gradle plugin; end-to-end tests
intellij-plugin/        STANDALONE build (not in the root build): IntelliJ plugin that opens the generated views
                        (`./gradlew -p intellij-plugin test buildPlugin`, first run downloads IntelliJ 2025.3)
detekt-rules/           detekt rule set (kept; to be repurposed, see PLAN.md post-v0.1.0)
gradle/libs.versions.toml   single version catalog, also imported by the two included builds
```

- The Gradle plugin refers to `compiler-plugin` / `annotations` / `runtime` by Maven coordinates;
  `includeBuild("compiler-plugin")` and the `dependencySubstitution` in `sample/build.gradle.kts`
  map them to local sources. A new consumer project inside this repo needs the same substitution.
- The Gradle plugin also registers `fieldValidatorRequireIntellijPlugin` under `prepareKotlinIdeaImport` (run by
  IntelliJ's Gradle sync) to add the IntelliJ plugin to `.idea/externalDependencies.xml`; property
  `fieldvalidator.intellijRequiredPlugin=false` turns it off. The plugin id lives in BuildConfig (INTELLIJ_PLUGIN_ID)
  and must match `intellij-plugin/build.gradle.kts`.
- Compiler plugins are version-locked: the Gradle plugin picks `compiler-plugin` for `libs.versions.kotlin` and
  `compiler-plugin-kotlin-<x.y>` for the older lines in BuildConfig.OLDER_KOTLIN_LINES (`KotlinLines`), and fails the
  build for any other Kotlin version. Catalog names must not start with `kotlin-` (that breaks `libs.versions.kotlin`). When bumping Kotlin, re-port the compiler APIs
  (FIR diagnostics, IR builders change between releases) and use a matching kctfork version.
- Kotlin compiler sources for API lookups: `kotlin-compiler-embeddable-<ver>-sources.jar` on Maven Central.

## How the plugin works (`compiler-plugin/.../compilerplugin`)

- `ConstraintSpec.kt` is the single table of constraints: per annotation, which `TypeCategory` it
  accepts, which runtime function implements it, how its arguments are passed, and how to validate
  the arguments at compile time. Used by both the FIR checker and the IR extension.
- `Constraints.kt` decodes annotation `IrConstructorCall`s into `DecodedConstraint`s.
- `ValidatedIrGenerationExtension.kt` finds, per class, the primary-constructor parameters with
  constraints. Annotations are merged from three IR places (parameter, property, backing field)
  and de-duplicated, because K2 mirrors a parameter annotation onto the property.
  - Property parameters: one synthetic `init {}` block (after the ctor-parameter properties)
    reads the backing fields and calls `runtime` check functions. Works for private properties,
    `copy()`, secondary constructors, value classes.
  - Plain parameters: checks inserted right after the delegating super call in the primary ctor.
  - `var` property parameters: checks also inserted at the start of the setter (`insertIntoSetter`); the
    setter's origin is changed to DEFINED so the JVM backend keeps calling it instead of writing the field.
  - `FunctionProcessor`: parameters of functions / secondary constructors are checked on entry (origin
    DEFINED or LOCAL_FUNCTION only, so generated `copy()` etc. are skipped). `CheckEmitter` builds the calls.
  - kotlinx.serialization's synthetic decoding constructor: if it already exists when we run,
    the same checks are appended; if we run first, serialization copies our init block. Both
    plugin orders are tested (`SerializationTest`).
- `ValidationDeclarationGenerator.kt` (FIR) declares the private `validate()` members on constrained classes; `ClassProcessor` (IR) fills
  their bodies and adds the `init` calls. If FIR missed a class (aliased import) IR creates the member itself.
- `GeneratedCodeDumper.kt` / `GeneratedSourceView.kt` write the KSP-style view to `build/generated/field-validator/<compilation>/`
  (`kotlin/` labelled [FIR]/[IR] views, `ir/` raw dumps). The compiler option `dumpDir` comes from the Gradle plugin
  (`fieldvalidator.dumpGeneratedCode`, default true). Keep the views valid Kotlin syntax (a test parses them).
- `ValidatedFirCheckers.kt` reports compile errors (FIR) with real source locations. Option `requireMessages` (Gradle:
  `fieldvalidator.requireMessages` property or `fieldValidator { requireMessages }`, per module; `FieldValidatorExtension`)
  makes a missing `message` an error. The IDE FIR jars read the same option (`IdeFirCompilerPluginRegistrar`).
- Checks call `runtime/.../Checks.kt` (overloaded per type; the IR picks the overload whose `value`
  parameter accepts the property type, exact nullability first). They are fail-fast, treat `null` as
  valid, and never put the value in messages. `Checks.kt` / `ChecksJvm.kt` are GENERATED: edit
  `runtime/tools/generate_checks.py` and run `python3 runtime/tools/generate_checks.py`.

## Adding a new constraint

1. Annotation in `annotations` (SOURCE retention; targets VALUE_PARAMETER, FIELD, PROPERTY).
2. Add its `ConstraintSpec` in `ConstraintSpec.kt` (type category, runtime function, extra args, argument validation).
3. Add the runtime check function(s) to `runtime/tools/generate_checks.py` and regenerate (first four
   parameters are always `className, property, message, value`; extras follow; a `vararg` goes last).
4. Add tests in `plugin-tests` (valid, violation, message, and FIR error cases) and an example in `sample`.
