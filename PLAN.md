# field-validator — plan to v0.1.0

Hand this file to Claude Code at the repo root ("Read PLAN.md and start Phase 0").
Work one phase at a time. Each phase ends with a green `./gradlew build` and a commit.
Use Sonnet subagents for implementation tasks; keep the main session for review and decisions.

---

## Goal

**An instance of an annotated class can never exist with invalid field values.**
Constraints are declared with annotations; the compiler inserts the checks into the class's
own constructor, so they cover private properties, `copy()`, secondary constructors and every
other call site, with no manual `validate()` call and no reflection.

## Why the current design doesn't meet that goal yet

Today:
1. KSP (`:processor`) generates a separate `private object UserValidator` whose code reads
   `target.name`, `target.email`, … (`ValidatorProcessor.kt`, `val propAccess = "target.$propName"`).
2. The IR plugin injects `UserValidator.validate(this)` at the end of the constructor.

Problem: `UserValidator` is a separate class, so `target.somePrivateField` does not compile.
That is the same limitation the move to a compiler plugin was meant to remove. KSP cannot fix it,
because KSP can only add new files. It cannot put code inside `User`.

## Target architecture (v0.1.0)

Drop KSP. The compiler plugin does everything:

| Phase of kotlinc | Module | Responsibility |
|---|---|---|
| FIR (frontend) | `:compiler-plugin` | Compile errors with real source locations: wrong annotation for the property type (already exists), invalid regex in `@Pattern`, `min > max` in `@Range`, empty `@Distinct`, constraint on an unsupported declaration |
| IR (backend) | `:compiler-plugin` | Insert the check statements directly into the primary constructor |
| Gradle | `:compiler-plugin-gradle` | Apply the compiler plugin and add `:annotations` + `:runtime` to the consumer's dependencies automatically |

Modules after the change: `annotations`, `runtime`, `compiler-plugin`, `compiler-plugin-gradle`,
`sample`, `plugin-tests` (or tests inside `compiler-plugin`). Delete `processor`. The old
`detekt-rules` type-mismatch rule is superseded by the FIR checker (a real compiler error); remove
that rule, but keep the `detekt-rules` module: it is repurposed for the hardcoded-invalid-value
rule (see "Post-v0.1.0 additions"). Mention the change in the README.

### What the plugin generates

For

```kotlin
class User(
    @Pattern("[A-Za-z ]{2,32}") private val name: String,
    @Range(min = 18, max = 150) val age: Int,
)
```

the constructor behaves exactly as if it had been written:

```kotlin
class User(private val name: String, val age: Int) {
    init {
        if (!NAME_PATTERN.matches(name)) throw ValidationException(/* User.name: does not match pattern */)
        if (age < 18 || age > 150) throw ValidationException(/* User.age: must be in 18..150 */)
    }
    // NAME_PATTERN = a private static Regex field, compiled once per class, not once per instance
}
```

Design decisions (defaults; change them before Phase 2 if you disagree):

1. **Check the constructor parameters, not the properties, and do it first.** Insert the checks
   right after the delegating `super()` call, before any field is assigned. An invalid object is
   then never even partly built, and private properties and plain (non-`val`) parameters work
   with no special handling. This is the strongest form of "invalid objects can't exist".
2. **Find annotations in three places**: on the parameter, `@property:` and `@field:`. Merge them,
   as `ValidatorProcessor` and the FIR checker already do.
3. **Fail fast** for v0.1.0: throw on the first violation. `ValidationException` still carries a
   `ValidationResult`, so collecting every violation can come later behind an option without
   breaking the API.
4. **Nullable types:** a `null` value passes every constraint. Constraints describe the value
   when there is one. Document this.
5. **Error messages contain class, property and constraint, never the value.** Values like emails
   are personal data that can end up in logs. A custom `message` stays supported.
6. **Regex is compiled once per class**, in a synthetic private static field. If that turns out
   to be too hard in IR, build it per construction for v0.1.0 and record it as a known limitation.

## Phase 0: recover and clean up (do first)

- Many source files are missing from the working tree (`git status` shows them as deleted). The
  last commit has them all. Run `git restore .` once you're sure nothing newer exists elsewhere,
  for example in iCloud.
- Delete the `.kotlin/` error logs and add `.kotlin/` and `.idea/` (except shared files) to `.gitignore`.
- Remove `_claude_transfer/` from the parent folder when finished (it was only a temporary copy).
- **Accept:** `./gradlew build` passes on the current code before anything changes.

## Phase 1: toolchain and build setup

- Upgrade to the **latest stable Kotlin 2.x**. Look it up; don't guess. Upgrading removes the
  `-Xskip-metadata-version-check` hack in `compiler-plugin-gradle`. Use Gradle 9.x with JDK 17
  or newer as the toolchain.
- The IR APIs used today (`putValueArgument`, `irCall`, `referenceClass`) changed in recent Kotlin
  versions. Fix the deprecations against the pinned version rather than suppressing them.
- **Replace the `mavenLocal()` workflow with an included build:**
  `pluginManagement { includeBuild("compiler-plugin-gradle") }` or the convention-plugin
  equivalent, so `./gradlew build` works on a fresh clone. Use a build-config generator (for
  example `com.github.gmazzo.buildconfig`) so the Gradle plugin knows the plugin's group,
  artifact and version without hardcoded strings.
- At apply time, the Gradle plugin should check the consumer's Kotlin version and fail with a
  clear message if it isn't supported. Compiler plugins only work with the Kotlin version they
  were built against.
- **Accept:** fresh clone → `./gradlew build` passes with no `mavenLocal`.

## Phase 2: spike (answer these questions before the full rewrite)

Write throwaway tests that answer each question, and record the answers in
`docs/design-notes.md`:

1. Are `SOURCE`-retention annotations on parameters, properties and fields visible in IR for the
   module being compiled? If not, change them to `BINARY` retention.
2. **kotlinx.serialization:** does the serialization plugin's generated deserialization
   constructor (the one with the `SerializationConstructorMarker` parameter) run the primary
   constructor's checks? If not, the plugin must also insert checks there. This is the most
   likely hole in the "can never exist" promise.
3. `@JvmInline value class`: can checks be inserted into its constructor? If not, report a FIR error.
4. The order in which the plugin's IR extension and the serialization plugin's run.

## Phase 3: move the checks into IR

- Implement the checks for `Range` (all six numeric types), `Pattern` and `Distinct` (string and
  numeric) as IR statements in the primary constructor, following the decisions above.
- Secondary constructors must delegate to the primary constructor (Kotlin requires that) so they
  are covered automatically. Add a test that proves it.
- `data class` `copy()` calls the constructor, so it is covered. Add a test.
- Remove `:processor`, the KSP plugin and KotlinPoet.
- Update `CLAUDE.md`: it still describes `@Validated` and KSP.
- **Accept:** every case in "Test matrix" passes.

## Phase 4: complete the FIR checks

Add compile errors, with tests, for:
- invalid regex in `@Pattern` (compile it during FIR checking)
- `@Range(min > max)`
- `@Distinct` with no values
- a constraint on a property with no constructor parameter (body-declared `val`): not
  supported in v0.1.0, so make it an error, not a silent no-op
- the existing type-mismatch checker: keep it and test it

## Test matrix

Use **kotlin-compile-testing** (the maintained fork, `dev.zacsweers.kctfork`; pick the version
that matches the pinned Kotlin version) to compile snippets with the plugin and run them.

| Case | Expectation |
|---|---|
| Valid values | Instance is created |
| Each constraint type × each numeric type, at the edges (min, max, min-1, max+1) | Passes / throws correctly |
| Private `val`, plain constructor parameter | Checked |
| `copy()` with an invalid value | Throws |
| Secondary constructor | Checked |
| Nested class, inner class, generic class | Checked |
| Nullable property, `null` value | Passes |
| Annotation on param, `@property:`, `@field:` | All three work |
| kotlinx.serialization decode of invalid JSON | Throws (needs Phase 2.2) |
| Class with no constraints | Bytecode unchanged |
| Inheritance: subclass and superclass both constrained | Both checked, superclass first |
| Wrong annotation type / bad regex / min>max | Compile error at the annotation's location |
| Error message | Contains class + property + constraint, not the value |

Also keep the end-to-end tests in `:sample`, so the real Gradle plugin is tested as well, not
only the compiler-testing harness.

## Phase 5: README, docs and sample

The README is where the design thinking shows. Structure:

1. **One-line pitch + 10-line example.**
2. **The problem:** objects that exist in an invalid state, and the bugs that follow far from
   where they were created.
3. **Why not just `require()` in `init`?** Answer honestly: it works, and it's what the plugin
   generates. The library adds declarative constraints in one place, consistent messages,
   compile-time checks of the constraints themselves (bad regex, wrong type, min > max), and
   checks nobody can forget to write.
4. **Why a compiler plugin, not KSP or reflection:** KSP can't add code inside a class or reach
   private members (the history of this project is the evidence: the KSP-only version, then
   KSP + IR, then IR only). Reflection costs runtime speed and runs too late.
5. **How it works:** a FIR/IR diagram plus the "behaves as if you wrote" snippet.
6. **Guarantees and limitations:** bypassed by Java reflection, `Unsafe`, Gson and
   deserializers that skip constructors. Version-locked to Kotlin X.Y. JVM-only in v0.1.0.
7. **Comparison:** have Claude Code research Jakarta Bean Validation, Konform and any other
   active Kotlin validation libraries, verify they're current, and write one honest line each
   about where they're a better choice.
8. **Compatibility table:** plugin version ↔ Kotlin version.
9. Installation, constraint reference, the custom message option, contributing.

Also add: `CHANGELOG.md`, a `LICENSE` (Apache-2.0 is standard for Kotlin libraries), KDoc on
the public API, and a `:sample` that runs with `./gradlew :sample:run` and shows a valid object,
an invalid one, `copy()` and JSON decoding.

## Phase 6: CI and publishing setup

- GitHub Actions: build and test on every push and PR (JDK 17); a release workflow on `v*` tags.
- Publishing: use `com.vanniktech.maven.publish` for `annotations`, `runtime` and
  `compiler-plugin` to **Maven Central (Central Portal)**. Publish `compiler-plugin-gradle` to the
  **Gradle Plugin Portal** so consumers need no extra repository setup.
- Group: `io.github.abdullahkhan118`. The namespace is verified through GitHub on the Central Portal.
- Secrets (Central token, GPG key) live only in GitHub Actions secrets, never in the repo.
- **Accept:** `./gradlew publishToMavenLocal` produces signed-ready artifacts with full POM
  metadata (name, description, URL, license, developer, SCM). The real publish is a manual step.

## Phase 7: release

Tag `v0.1.0`, publish, check the artifact resolves from a fresh project, and pin the repo on
GitHub. Then write the article: "Making invalid objects impossible: a Kotlin compiler plugin,
from KSP to IR". The KSP → IR story and the Phase 2 findings make the best material.

## Out of scope for v0.1.0 (put in the README's roadmap)

Collect-all-violations mode, Kotlin Multiplatform targets, custom user-defined constraints,
cross-field rules (`endDate > startDate`). (Validation of properties declared in the class body has since been
done.) The full, prioritized list now lives in the README's Roadmap section.

**Decision (2026-12-19): constraint messages stay optional.** Every constraint has a precise default message
(`User.age: must be in 18..150`); `message = "..."` overrides it. Requiring it would force boilerplate that is often
worse than the default. A Gradle option to require messages, for teams that want every text written deliberately,
is on the roadmap.

## Post-v0.1.0 additions (added by user, Phase 0)

Since the library knows every constraint on a class, it can also help test and lint the class:

1. **Auto-generated tests.** For each constrained class, generate test functions that build one
   valid instance and, per constraint, an instance at each boundary (min-1 / max+1, non-matching
   pattern, value outside `@Distinct`), asserting `ValidationException`. Open question: generate
   via the compiler plugin or a Gradle task writing into `src/test`.
2. **Detekt rule for hardcoded invalid values.** Repurpose `:detekt-rules`: flag constructor
   calls (and `copy()`) of constrained classes whose literal arguments violate the declared
   constraints, so the mistake shows up in the IDE through detekt's IntelliJ integration.
3. **IntelliJ plugin.** Scoped in [`docs/intellij-plugin-plan.md`](docs/intellij-plugin-plan.md). New module `:intellij-plugin` (inspection + quick fixes: "generate tests",
   highlight constraint-violating literals, show constraints on hover). Note that the K2 compiler
   plugin's FIR errors do not appear in the IDE editor by default, so IntelliJ-side inspections
   are the way to surface them.

Ordering: after Phase 7 (v0.1.0) unless the user pulls them forward.
