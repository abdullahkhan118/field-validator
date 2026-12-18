# field-validator

A Kotlin **compiler plugin** that makes invalid objects impossible: constraints declared with
annotations are checked inside the class's own constructor path. (The full README is rewritten in Phase 5.)

Constrain a class's properties with `@Range` (numeric, one per type:
`annotations.numeric.{int,long,double,float,short,byte}`), `@Distinct` (`annotations.string` for
`String` values, `annotations.numeric.*` for numeric ones), or `@Pattern` (`annotations.string`) —
there's no separate marker annotation to opt the class in; having at least one constrained
property is itself the signal. Constructing an invalid instance throws immediately, reporting
only the first violated constraint (fail-fast) — with no explicit `init` block or `validate()`
call required anywhere in your code, and no way to reach the generated validator except through
that automatic call (it's generated `private`).

## Modules

- `annotations`: the constraint annotations (`@Range`, `@Pattern`, `@Distinct`)
- `runtime`: `ValidationResult` / `ValidationError` / `ValidationException` and the check functions the inserted code calls
- `compiler-plugin`: the Kotlin compiler plugin (FIR checks + IR insertion of the checks into the constructor)
- `compiler-plugin-gradle`: the Gradle plugin that applies the compiler plugin and adds `annotations` + `runtime`
- `plugin-tests`: compile-and-run tests for the compiler plugin (kotlin-compile-testing)
- `sample`: example usage with a `kotlinx.serialization` data class
- `detekt-rules`: detekt rules (to be repurposed, see Roadmap)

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

No local publishing step is needed. The Gradle plugin (`compiler-plugin-gradle`) is an included
build resolved through `pluginManagement`, and the compiler plugin (`compiler-plugin`) is an
included build whose Maven coordinates are substituted with the local source.

```sh
./gradlew build
./gradlew :sample:run
```

Requires a JDK 21 on the machine (the build uses a Java 21 toolchain and emits Java 17 bytecode).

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
