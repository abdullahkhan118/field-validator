# field-validator

A Kotlin field-validation library in the spirit of `javax.validation`, built with **KSP**
(Kotlin Symbol Processing) for compile-time code generation, a **Kotlin compiler plugin** for
automatic construction-time validation, and **kotlinx.serialization** for model (de)serialization.

Constrain a class's properties with `@Range` (numeric, one per type:
`annotations.numeric.{int,long,double,float,short,byte}`), `@Distinct` (`annotations.string` for
`String` values, `annotations.numeric.*` for numeric ones), or `@Pattern` (`annotations.string`) —
there's no separate marker annotation to opt the class in; having at least one constrained
property is itself the signal. Constructing an invalid instance throws immediately, reporting
only the first violated constraint (fail-fast) — with no explicit `init` block or `validate()`
call required anywhere in your code, and no way to reach the generated validator except through
that automatic call (it's generated `private`).

## Modules

- `annotations` — the validation annotations (`@Range`, `@Pattern`, `@Distinct`)
- `runtime` — `ValidationResult` / `ValidationError` / `ValidationException` types
- `processor` — the KSP `SymbolProcessor` that generates a `private <ClassName>Validator` object
  for every class with at least one constraint-annotated property, with the actual
  constraint-checking logic
- `compiler-plugin` — a Kotlin compiler plugin (`IrGenerationExtension`) that injects a call to
  the generated `<ClassName>Validator.validate(this)` into each such class's constructor.
  See [`.claude/references/compiler-plugins.md`](.claude/references/compiler-plugins.md) for the
  full architecture, rationale, and gotchas — read that before changing anything here.
- `compiler-plugin-gradle` — the Gradle-facing plugin that wires `compiler-plugin`'s jar onto
  `kotlinc`'s classpath for any module that applies it
- `sample` — example usage with a `kotlinx.serialization`-annotated data class

## Usage

```kotlin
@Serializable
data class User(
    @field:Pattern(regex = "[A-Za-z ]{2,32}")
    val name: String,

    @field:Pattern(regex = "[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    val email: String,

    @field:Range(min = 0, max = 150)
    val age: Int,

    @field:Distinct(values = ["ADMIN", "USER", "GUEST"])
    val role: String,
)

// Throws ValidationException on the first violated constraint — no explicit call needed.
val user = User(name = "Ada Lovelace", email = "ada@example.com", age = 36, role = "ADMIN")
```

## Build & run

Because `compiler-plugin`/`compiler-plugin-gradle` are consumed as a normal Gradle subplugin (not
a `project(...)` dependency — see the reference doc above for why), they need to be published to
your local Maven repository once before anything that applies the plugin (e.g. `:sample`) can
resolve it:

```sh
./gradlew --configure-on-demand :compiler-plugin:publishToMavenLocal :compiler-plugin-gradle:publishToMavenLocal
./gradlew build
./gradlew :sample:run
```

You only need to repeat the `publishToMavenLocal` step after changing code in `compiler-plugin`
or `compiler-plugin-gradle` themselves.

## Roadmap

Planned after v0.1.0 (see `PLAN.md`):

- **Auto-generated tests** for constrained classes: valid instance plus boundary/invalid cases per
  constraint, asserting `ValidationException`.
- **Detekt rule** (`:detekt-rules`, repurposed) that flags hardcoded literal arguments violating a
  class's declared constraints, so problems show up in IntelliJ through detekt.
- **IntelliJ plugin** (`:intellij-plugin`) with inspections and quick fixes (generate tests,
  highlight invalid literals).
- The old detekt type-mismatch rule is being replaced by a compiler (FIR) error, and the KSP
  `processor` by direct IR insertion into constructors, because KSP cannot add code inside a class.
