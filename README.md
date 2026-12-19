# field-validator

**A Kotlin compiler plugin that makes invalid objects impossible.** Declare constraints with
annotations; the compiler inserts the checks into the class's own constructor path.

```kotlin
import io.github.abdullahkhan118.fieldvalidator.annotations.*

class User(
    @Pattern("[A-Za-z ]{2,32}") private val name: String,
    @Range(min = 18, max = 150) val age: Int,
    @OneOf(strings = ["ADMIN", "USER"]) val role: String,
    @Email val email: String,
    @Size(max = 5) val nicknames: List<String>,
)

User("Ada Lovelace", 36, "ADMIN", "ada@example.com", listOf("Ada"))   // ok
User("Ada Lovelace", 7, "ADMIN", "ada@example.com", emptyList())      // ValidationException: User.age: must be in 18..150
// copy(), secondary constructors and JSON decoding are checked the same way
```

No `validate()` call to forget, no reflection, no runtime scanning.

## The problem

An object that exists in an invalid state (a negative age, a malformed e-mail) is a bug waiting
to surface somewhere far from where the object was created: in a database constraint, in a
downstream service, in a log line nobody can trace. The cheapest place to stop it is the
constructor, so that an invalid instance can never be observed by any other code.

## Why not just `require()` in `init`?

It works, and it is exactly what this plugin generates. What the library adds:

- constraints are declarative and live next to the property, in one consistent place;
- consistent failure messages (class, property, constraint) that never contain the value;
- compile-time checks of the constraints themselves: a regex that does not compile, `min > max`,
  an empty `@OneOf`, or a numeric constraint on a `String` is a compile error;
- checks nobody can forget to write, including for `copy()` and deserialization paths.

## Why a compiler plugin, not KSP or reflection

KSP can only add new files. It cannot put code inside `User`, and the generated `UserValidator`
cannot read `User`'s private properties. This project's history is the evidence: first a KSP
processor that generated a validator object, then KSP plus an IR plugin that called it, and
finally an IR-only plugin that inserts the checks itself (the KSP processor is gone).
Reflection costs runtime speed and runs too late, after the object already exists.

## How it works

```
 your source                 kotlinc
 ───────────                 ─────────────────────────────────────────────
 @Range(min = 1) val x  ──►  FIR   compile errors at the annotation
                                    (wrong type, bad regex, min > max, empty @OneOf,
                                     constraint on an unsupported declaration)
                        ──►  IR    checks inserted into the constructor path
                        ──►  JVM bytecode
```

`class User(@Range(min = 18, max = 150) val age: Int)` behaves exactly as if you had written:

```kotlin
class User(val age: Int) {
    private fun validate() {
        checkRange("User", "age", "", this.age, 18, 150)   // throws ValidationException on violation
    }
    init { this.validate() }       // right after the constructor properties
}
```

The generated code lives **inside the class** (no separate validator class) and is `private`, so only the object
itself can call it. Like kotlinx.serialization, the work is split in two compiler phases:

- **FIR** declares the private members on every class that has constraints, so they are real members the
  compiler and tools know about; it also reports the compile errors above.
- **IR** fills in their bodies and adds the `init` blocks that call them.

Where each kind of value is checked:

| Value | Checked |
|---|---|
| constructor `val` / `var` property | by validate, called from an `init` placed right after the constructor properties, so invalid values never reach the body initializers |
| plain constructor parameter | first thing in the constructor, before any field is assigned |
| property declared in the class body | by validateBody, called from an `init` at the end of the class (the initial value), and by its setter |
| any `var` | at the start of its setter, so later assignments are checked too |
| fields assigned by secondary constructors | classes without a primary constructor call the check at the end of each constructor; otherwise the setter / init covers them |
| function and secondary-constructor parameters | on entry |
| kotlinx.serialization decoding | the decoding constructor calls the same private methods |

To see the generated code, run `javap -p -c -classpath build/classes/kotlin/main your.package.User`, or use IntelliJ's
Tools > Kotlin > Show Kotlin Bytecode > Decompile. See [`docs/design-notes.md`](docs/design-notes.md) for why
(the spike showed that kotlinx.serialization's synthetic decoding constructor bypasses the primary constructor,
and that value classes only run `init` blocks).

### Seeing the generated code

Like KSP's `build/generated/ksp/`, every build writes what the plugin generated to
`build/generated/field-validator/<compilation>/`. It is **on by default**, needs no IDE plugin or setting, and the build
log says where it is:

```
field-validator: view the generated code in build/generated/field-validator/main/kotlin (6 file(s); disable with -Pfieldvalidator.dumpGeneratedCode=false)
```

- `kotlin/<package>/<Class>.kt`: a readable Kotlin view of what the plugin added to each class. Every part is labelled
  **`[FIR]`** (declared by the plugin's frontend extension, the members an IDE running the plugin would show) or
  **`[IR]`** (added by its backend extension: method bodies, `init` blocks, setter checks, constructor calls).
- `kotlin/<package>/<SourceFile>Functions.kt`: the checks inserted at the entry of functions and constructors.
- `ir/<fully.qualified.Class>.ir.txt`: the compiler's raw Kotlin-like dump of the whole class after the plugin ran.

The views are valid Kotlin syntax, so IntelliJ highlights them, but they are not compiled. For example,
`kotlin/com/example/Settings.kt`:

```kotlin
class Settings {
    // [FIR] declared: private fun validateBody(): Unit
    // [IR]  body:
    private fun validateBody() {
        checkRange(className = "Settings", property = "retries", message = "", value = this.retries, min = 1L, max = 10L)
        checkNotBlank(className = "Settings", property = "label", message = "", value = this.label)
    }

    // [IR] check inserted at the start of the setter: every assignment is validated
    var retries: Int
        set(value) {
            checkRange(className = "Settings", property = "retries", message = "", value = value, min = 1L, max = 10L)
            field = value
        }

    // [IR] appended to the end of constructor(label: String):
    //     validateBody()
}
```

Turn it off with a Gradle property:

```properties
# gradle.properties
fieldvalidator.dumpGeneratedCode=false
```

Why the source editor itself cannot show this: IntelliJ runs only the compiler plugins it bundles (that is how
kotlinx.serialization's `serializer()` appears without installing anything), and it never builds IR, so method bodies,
`init` blocks and setter checks are not visible for any compiler plugin. The generated folder is the
zero-install way to see them.

### Failures point at the annotation

The code generated for a constraint is attributed to the annotation's own source line. When a validation fails, the stack
trace frame (`User.validate(User.kt:12)`) is a link IntelliJ makes clickable on its own, and it lands on
the violated `@Range` line. This needs no plugin or setting. The same line shows in the debugger when you step through a constructor.

## Guarantees and limitations

- Checked on every normal construction path: primary and secondary constructors, `copy()`,
  nested/inner/generic/local classes, `@JvmInline value class`, and kotlinx.serialization
  decoding, whichever order the two compiler plugins run in.
- **Java callers** get the same checks: they are in the Kotlin class's own bytecode (constructors, setters,
  functions), not in the Kotlin caller. `ValidationException` is an `IllegalArgumentException`.
- **Not** checked: instances created by Java reflection that bypasses constructors, `Unsafe`,
  Gson and other deserializers that skip constructors.
- `null` passes every constraint (constraints describe the value when there is one).
- Fail-fast by default: the first violated constraint throws, in parameter then annotation order
  (`collectAllViolations` reports them all).
- Constraints go on constructor parameters, class properties that have a backing field (not computed, delegated,
  extension or top-level ones), function parameters, and the type arguments of collections, arrays and maps.
- Messages contain class, property and constraint, never the value (values are often personal data).
- Regexes are compiled once per pattern and cached, not once per class in a static field.
- **Built for Kotlin 2.5.x and 2.4.x** (the Gradle plugin picks the matching compiler plugin); other Kotlin versions
  are refused with a clear error.
- **Kotlin/JVM and Kotlin Multiplatform**: JVM, JS, Wasm (`wasmJs`, `wasmWasi`) and Native (macOS, iOS, Linux,
  Windows). In common code every constraint works except those on JVM-only types (`BigInteger`, `BigDecimal`,
  `java.time`, `java.util.Date`); generated tests are JVM projects only.
- The IR/FIR compiler APIs are not stable; each new Kotlin release needs a plugin release.

## Compatibility

Releases use calendar versioning, `YYYY.MM.MICRO`. Each release ships a compiler plugin per supported Kotlin line
(`compiler-plugin` for the current one, `compiler-plugin-kotlin-2.4` for 2.4); the Gradle plugin picks the one that
matches your project's Kotlin version.

| field-validator | Kotlin | JDK to build / run | Gradle |
|---|---|---|---|
| 2026.12.x | 2.5.x, 2.4.x | build on 21, bytecode targets 17 | 9.x |

## Installation

field-validator is published to **GitHub Packages**. GitHub requires authentication even to read public
packages: create a personal access token with the `read:packages` scope and put it in
`~/.gradle/gradle.properties` (`gpr.user=<github user>`, `gpr.token=<token>`).

```kotlin
// settings.gradle.kts
fun RepositoryHandler.fieldValidator() = maven {
    url = uri("https://maven.pkg.github.com/abdullahkhan118/field-validator")
    credentials {
        username = providers.gradleProperty("gpr.user").orNull
        password = providers.gradleProperty("gpr.token").orNull
    }
}
pluginManagement { repositories { fieldValidator(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { fieldValidator(); mavenCentral() } }
```

```kotlin
// build.gradle.kts of a Kotlin/JVM module
plugins {
    kotlin("jvm") version "2.5.0"
    id("io.github.abdullahkhan118.fieldvalidator") version "2026.12.0"   // use the latest release, see the Releases page
}
```

The plugin adds `annotations` and `runtime` to `implementation` and the compiler plugin to kotlinc.
The jars are also attached to each [GitHub Release](https://github.com/abdullahkhan118/field-validator/releases).

### IntelliJ plugin (suggested automatically)

The **field-validator IntelliJ plugin** puts a gutter icon on every constrained class and function. Clicking it, or
**Code | Show Generated Code (field-validator)**, opens the generated code described in
[Seeing the generated code](#seeing-the-generated-code).

With the plugin installed, the editor also runs field-validator's frontend (FIR) part, like it runs kotlinx.serialization's:
the Kotlin plugin's grey "generated declarations" block shows `private fun validate()` inside your class, and constraint
mistakes (bad regex, wrong type, `min > max`) are underlined while you type. What the backend (IR) adds is drawn by the
field-validator plugin as grey blocks of its own: `init { validate() }` right after the constructor properties,
`init { validateBody() }` at the end of the class, the checks in constrained `var` setters and at function entry.
Alt+Enter on a constraint offers **Add a message to the constraint** (inserts `message = ""`), handy with
`requireMessages`.

You do not have to look for it: when IntelliJ syncs a project that applies the field-validator Gradle plugin, the Gradle
plugin lists the IntelliJ plugin under the project's **Required Plugins** (`.idea/externalDependencies.xml`). IntelliJ then
shows a notification offering to install it with one click. Only that one entry is added to the file, and an existing
file in an unknown format is never overwritten. Turn this off with:

```properties
# gradle.properties
fieldvalidator.intellijRequiredPlugin=false
```

The plugin is published on GitHub, as a custom plugin repository (IntelliJ IDEA 2025.3 or newer). Add it once:

1. Settings | Plugins | gear icon | **Manage Plugin Repositories...** | **+**
2. Paste `https://github.com/abdullahkhan118/field-validator/releases/latest/download/updatePlugins.xml`
3. Search for **field-validator** on the Marketplace tab and install it. IntelliJ then offers updates with each release.

Every GitHub Release also has the zip attached for Install Plugin from Disk, and
`./gradlew -p intellij-plugin buildPlugin` builds it locally (`intellij-plugin/build/distributions/`).

### Kotlin Multiplatform

Apply the plugin to a multiplatform module the same way; the annotations and runtime are added to `commonMain`:

```kotlin
plugins {
    kotlin("multiplatform")
    id("io.github.abdullahkhan118.fieldvalidator")
}

kotlin {
    jvm()
    js { nodejs() }   // or browser()
    wasmJs { nodejs() }
    iosArm64(); iosSimulatorArm64(); macosArm64(); linuxX64(); mingwX64()   // any Native targets
}
```

The libraries are published for `jvm`, `js`, `wasmJs`, `wasmWasi`, `macosArm64`, `iosArm64`, `iosSimulatorArm64`,
`linuxX64`, `linuxArm64` and `mingwX64`.

Constraints in common code are checked on every target, with the same messages. The generated code views are written
per target (`build/generated/field-validator/jvmMain`, `jsMain`, ...). See [`sample-multiplatform`](sample-multiplatform),
whose common tests run on every target the host can execute (`./gradlew :sample-multiplatform:allTests`: on a Mac the
JVM, JS and Wasm on Node, macOS and the iOS simulator; CI also runs Linux).

## Constraint reference

One flat package: `io.github.abdullahkhan118.fieldvalidator.annotations`. Put a constraint on a
**primary-constructor parameter** (also written `@property:` / `@field:`). The plugin picks the check from the
property's type, and using an annotation on a type it does not support is a compile error.
`null` passes every constraint, except `@NotEmpty` / `@NotBlank`, which are compile errors on nullable types.
Each annotation takes an optional `message` that replaces the default text.

| Annotation | Applies to | Passes when | Default message |
|---|---|---|---|
| `@Range(min, max)` | `Byte`, `Short`, `Int`, `Long`, `BigInteger` | `min <= value <= max`; an omitted bound is unbounded | `must be in 18..150`, `must be at least 18`, `must be at most 150` |
| `@DecimalRange(min, max, minInclusive, maxInclusive)` | `Float`, `Double`, `BigDecimal` | between the bounds; `NaN` fails; a `BigDecimal` is compared exactly with the bound's decimal text | `must be in (0.0, 1.5]` |
| `@Positive` / `@PositiveOrZero` | any number, including `BigInteger` / `BigDecimal` | `> 0` / `>= 0` | `must be positive` |
| `@Negative` / `@NegativeOrZero` | any number | `< 0` / `<= 0` | `must be negative` |
| `@NonZero` | any number | `!= 0` | `must not be zero` |
| `@OneOf(strings = [...])` | `String` | value is listed (case sensitive) | `must be one of [ADMIN, USER]` |
| `@OneOf(integers = [...])` | `Byte`, `Short`, `Int`, `Long`, `BigInteger` | value is listed | `must be one of [1, 2, 3]` |
| `@OneOf(decimals = [...])` | `Float`, `Double`, `BigDecimal` | value is listed (`BigDecimal`: numerically, `1.50` = `1.5`) | `must be one of [0.1, 0.5]` |
| `@Digits(integer, fraction)` | `Byte`, `Short`, `Int`, `Long`, `BigInteger`, `BigDecimal` | at most `integer` digits before and `fraction` after the point (trailing zeros ignored) | `must have at most 6 integer and 2 fraction digits` |
| `@Pattern(regex, ignoreCase)` | `String` | the **whole** string matches | `does not match pattern '[a-z]+'` |
| `@NotBlank` | `String` (non-null) | has a non-whitespace character | `must not be blank` |
| `@Email` | `String` | looks like `local@domain.tld` | `must be a valid email address` |
| `@Size(min, max)` | `String`, `Collection` (`List`, `Set`, ...), `Map`, arrays | length or size in range | `size must be in 1..5`, `length must be exactly 3` |
| `@FixedSize(n)` | same as `@Size` | exactly `n` | `size must be exactly 3` |
| `@NotEmpty` | same as `@Size` (non-null) | not empty | `must not be empty` |
| `@AssertTrue` / `@AssertFalse` | `Boolean` | the value is `true` / `false` | `must be true` |
| `@Past` / `@PastOrPresent` | `LocalDate`, `LocalDateTime`, `Instant`, `ZonedDateTime`, `OffsetDateTime`, `java.util.Date` | before now / before or at now | `must be in the past` |
| `@Future` / `@FutureOrPresent` | same as `@Past` | after now / at or after now | `must be in the future` |

Notes:
- **Names:** `@OneOf` was called `@Distinct` in earlier previews (renamed: "distinct" suggests uniqueness) and is one
  annotation with three typed parameters (`strings`, `integers`, `decimals`); give exactly one, matching the property type.
  The six per-type `Range`/`Distinct` packages became one `@Range` (integers) plus `@DecimalRange` (floating point).
  `@Min` / `@Max` from Jakarta are `@Range(min = ...)` / `@Range(max = ...)`.
- **Lists of objects:** a `List<User>` needs no cascade annotation, every `User` validates itself when it is built.
  The list itself can carry `@Size`, `@FixedSize` or `@NotEmpty`. Uniqueness is what `Set` is for.
- **Elements, keys and values:** put a constraint on a type argument to check every element of a `List`, `Set`,
  other `Iterable` or array, or every key or value of a `Map`. Failures name the position, never the value:

  ```kotlin
  class Mailing(@NotEmpty val recipients: List<@Email String>, val priorities: Map<@NotBlank String, @Range(min = 1, max = 5) Int>)
  // Mailing.recipients[1]: must be a valid email address      Mailing.priorities.values[0]: must be in 1..5
  ```

  One level deep (`List<List<@Email String>>` is a compile error: use a value class for the inner value).
- **Time:** "now" comes from `ValidationClock.clock` (the system clock by default; set it in tests).
  The check runs at construction, not continuously.
- **Arguments are checked at compile time:** an invalid regex, `min > max`, an empty `@OneOf`, a negative size, or
  an unsatisfiable `@DecimalRange` is a compile error at the annotation.

```kotlin
@Range(min = 18, max = 150, message = "must be an adult") val age: Int   // User.age: must be an adult
```

### Generated boundary tests (optional, per module)

With `generateTests` on, the plugin writes boundary tests for every public constrained class and runs them with the
module's tests (`kotlin.test`, added for you):

```kotlin
// build.gradle.kts (or fieldvalidator.generateTests=true in gradle.properties)
fieldValidator { generateTests.set(true) }
```

```kotlin
// build/generated/field-validator/tests/.../AgeConstraintsTest.kt (generated)
class AgeConstraintsTest {
    @Test fun `years = -1 is rejected`() { assertFailsWith<ValidationException> { Age(years = -1) } }
    @Test fun `years = 0 is accepted`() { Age(years = 0) }
    @Test fun `years = 150 is accepted`() { Age(years = 150) }
    @Test fun `years = 151 is rejected`() { assertFailsWith<ValidationException> { Age(years = 151) } }
}
```

Each constrained parameter gets the values on and just past its bounds (ranges, signs, sizes, `@OneOf`, blank,
`@Email`), with valid values for the other parameters; parameters with defaults are left out. A class is skipped
when no valid baseline can be built (a parameter of another type without a default, a `@Pattern` without a default,
a custom constraint or a `@Check` rule). They guard against a constraint being changed or removed by accident.
Tests of deleted classes stay until `./gradlew clean`.

### Invalid constant arguments are warnings

A call whose constant argument breaks a constraint can only throw, so the compiler warns at the argument, in the
build (CI included) and, with the IntelliJ plugin, in the editor while you type:

```
w: Main.kt:7:15 This value violates @Range (must be at least 18): the call always throws ValidationException.
```

It covers literals (also negative numbers) for the constraints a literal decides: ranges, signs, `@OneOf`, `@Pattern`,
`@NotBlank`, `@Email`, string sizes and `@AssertTrue`/`@AssertFalse`. Tests that pass invalid values on purpose can
suppress it with `@Suppress("CONSTANT_VIOLATES_CONSTRAINT")` (on a function, class or file).

### Custom constraints

Define your own constraint with an annotation marked `@Constraint` and an `object` that decides:

```kotlin
@Constraint(validatedBy = IbanValidator::class)
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
annotation class Iban(val message: String = "")

object IbanValidator : ConstraintValidator<CharSequence> {
    override val defaultMessage = "must be a valid IBAN"
    override fun isValid(value: CharSequence): Boolean = /* ISO 13616 mod-97 check */
}

data class Payee(val name: String, @Iban val account: String)   // Payee.account: must be a valid IBAN
```

It works everywhere a built-in constraint does (constructors, `copy()`, setters, function parameters, elements). The
validator must be an `object` and its type argument must accept the annotated type, otherwise it is a compile error.
A `message` parameter on the annotation, if present, replaces `defaultMessage`; `null` passes.

### Rules across properties: `@Check`

A rule that involves several properties is a member function returning `true` when the object is valid:

```kotlin
class Booking(val start: LocalDate, var end: LocalDate) {
    @Check(message = "end must not be before start")
    private fun datesInOrder() = !end.isBefore(start)
}

Booking(LocalDate.of(2026, 5, 2), LocalDate.of(2026, 5, 1))   // Booking.datesInOrder: end must not be before start
```

Rules run once the object is fully constructed (also for `copy()`, secondary constructors and JSON decoding) and after
every assignment to a `var` of the class. A failed assignment is undone before the exception is thrown, so the object
never holds a combination the rules reject. A rule must be a member function with no parameters that returns
`Boolean` and has a body; anything else is a compile error.

### Reporting every violation at once (optional, per module)

Checks are fail-fast by default: the first violation throws. For forms and APIs that should report every problem,
turn on `collectAllViolations`: every check of the object (or function call, or assignment) runs, and one
`ValidationException` carries all violations.

```kotlin
// fieldvalidator.collectAllViolations=true in gradle.properties, or fieldValidator { collectAllViolations.set(true) }
try {
    User(age = 5, email = "nope", name = "A")
} catch (e: ValidationException) {
    e.result.errors   // [User.age: must be at least 18, User.email: must be a valid email address, User.name: ...]
}
```

It is set like `requireMessages` below: the root `gradle.properties` for all modules, a module's own
`gradle.properties` for one, or the module's `fieldValidator { }` block, which wins. Properties declared in the class
body are checked after construction, so they are reported together in a second step if the constructor properties
are valid.

### Requiring messages (optional, per module)

Messages are optional: the default text is precise and names the class and property. A team that wants every
user-facing text written (and translated) deliberately can make `message` required. Then a constraint without a
non-blank `message` is a compile error at the annotation, in the build and in the editor:

```
e: User.kt:12:5 @Range needs a message: this module requires one on every constraint (...). Add message = "..." to it.
```

Turn it on for all modules, for some, or for all but some:

```properties
# gradle.properties at the root: every module
fieldvalidator.requireMessages=true
```

```properties
# api/gradle.properties: only this module
fieldvalidator.requireMessages=true
```

```kotlin
// build.gradle.kts of one module: always wins over the properties, so it can also turn it off for one module
fieldValidator {
    requireMessages.set(false)
}
```

### Setters: a `var` can never hold an invalid value

A constraint on a `var` constructor property is also checked on **every later assignment**, inside or outside the
class (`a.age = 500`, `age += 1`, a private `var` changed by a method). A rejected assignment throws and leaves
the old value untouched.

```kotlin
class Account(@Range(min = 0) var balanceCents: Long) {
    fun withdraw(@Positive cents: Long) { balanceCents -= cents }   // overdrawing throws, the balance is unchanged
}
```

JSON decoding and `copy()` go through the constructor, so they are covered as before. Only Java reflection or
`Unsafe` can bypass it.

### Function parameters

The same annotations work on parameters of functions and constructors that have a body: member, top-level,
extension, local and secondary-constructor parameters, also with default values. The check runs on entry,
so an invalid call never executes any of the body. Messages read `Class.function.parameter: ...`.

```kotlin
fun transfer(@NotBlank from: String, @NotBlank to: String, @DecimalRange(min = 0.0, minInclusive = false) amount: Double) = ...

transfer("alice", "bob", 0.0)   // ValidationException: transfer.amount: must be greater than 0.0
```

Not supported (compile error): abstract and interface functions without a body (put the constraint on the
implementation), `expect`/`external` functions, lambdas and property accessors. An overriding function carries
its own constraints; constraints are not inherited.

### Reusable rules with value classes

To reuse a rule, put it in a value class and use the type wherever the rule applies. Every instance is checked
when it is created (constructor, `copy()`, JSON decoding), so a field or parameter of that type can never hold an
invalid value, and the classes and functions that use it need no annotations of their own. A `@JvmInline` value
class is stored as the underlying value at runtime, so the type costs nothing extra.

```kotlin
@Serializable @JvmInline value class EmailAddress(@Email val value: String)
@Serializable @JvmInline value class Username(@Size(min = 3, max = 16) @Pattern("[a-z0-9_]+") val value: String)
@Serializable @JvmInline value class Age(@Range(min = 0, max = 150) val years: Int)
@Serializable @JvmInline value class Quantity(@Positive val value: Int)
@Serializable @JvmInline value class Price(@DecimalRange(min = 0.0, minInclusive = false) val amount: Double)

// No annotations needed: every field is a validated type. A nullable one accepts null.
@Serializable
data class Customer(val username: Username, val email: EmailAddress, val age: Age, val backupEmail: EmailAddress? = null)

// Value classes combine with ordinary constraints.
@Serializable data class OrderLine(val sku: String, val quantity: Quantity, val unitPrice: Price)
@Serializable data class Order(val customer: Customer, @NotEmpty val lines: List<OrderLine>)

// The same rule, reused in an unrelated place: this function cannot receive an unchecked String.
fun sendWelcome(to: EmailAddress, name: Username): String = "Welcome ${name.value}!"
```

```kotlin
EmailAddress("ada-at-example")   // ValidationException: EmailAddress.value: must be a valid email address
Username("A")                    // Username.value: length must be in 3..16 (constraints run in declaration order)
Price(0.0)                       // Price.amount: must be greater than 0.0

// Decoding goes through the value classes too, at any depth:
Json.decodeFromString<Order>("""{"customer":{...},"lines":[{"sku":"book","quantity":0,"unitPrice":12.5}]}""")
                                 // Quantity.value: must be positive
```

Messages name the value class (`EmailAddress.value`), not the class that holds it. The full example is in
[`ValueClasses.kt`](sample/src/main/kotlin/io/github/abdullahkhan118/fieldvalidator/sample/ValueClasses.kt).

A violation throws `ValidationException`; `exception.result.errors` holds `ValidationError(field, message, className)`.
A larger runnable example is in [`sample/`](sample/src/main/kotlin/io/github/abdullahkhan118/fieldvalidator/sample/Showcase.kt):
`./gradlew :sample:run`.

## Comparison

Verified against their public pages in December 2026:

- **[Jakarta Validation / Hibernate Validator](https://hibernate.org/validator/)** (spec 3.1, Hibernate
  Validator 9.x): the standard on the JVM, with cross-field rules, groups, custom constraints and
  framework integration. Better when you need those or run in Spring/Jakarta EE, at the price of reflection at runtime.
- **[Konform](https://github.com/konform-kt/konform)** (0.11.x): a type-safe, multiplatform DSL for
  validating data you already have. Better when you need Kotlin Multiplatform, validation separate
  from the class, or collected errors; it validates after construction.
- **[Valiktor](https://github.com/valiktor/valiktor)**: a fluent DSL with many built-in constraints;
  I could not confirm a recent release, so check its activity before adopting it.
- **[Akkurate](https://github.com/nesk/akkurate)**: a multiplatform DSL that supports async
  validation; better for multiplatform and suspending checks.

Choose this library when you want the guarantee that *no instance* exists in an invalid state on the JVM.

## Build from source

```sh
./gradlew build          # no mavenLocal step: both plugins are included builds
./gradlew :sample:run    # valid object, invalid one, copy(), JSON decoding
```

Requires a JDK 21 on the machine. Layout and internals: [`CLAUDE.md`](CLAUDE.md), [`docs/design-notes.md`](docs/design-notes.md).

Modules: `annotations`, `runtime`, `compiler-plugin`, `compiler-plugin-gradle`, `plugin-tests`, `sample`,
`detekt-rules`. The old detekt type-mismatch rule is superseded by the compiler (FIR) error, which is a real
build error with a source location; the module is kept to be repurposed (see Roadmap).

## Roadmap

Planned, roughly in priority order. Each item lands on its own small branch.

**Distribution**

1. **More Kotlin lines**: 2.5 and 2.4 are built and tested; add the next line (2.6) when it ships, as
   `compiler-plugin/kotlin-<version>` plus its tests.

**Decided against: validation groups** (different rule sets per context, as in Jakarta). Groups mean some rules are
skipped when an object is built, which breaks the guarantee that an instance is always valid. Use a separate type per
context instead, for example a value class with that context's rules (see [Reusable rules with value classes](#reusable-rules-with-value-classes)).

## Contributing

Issues and pull requests are welcome. Run `./gradlew build` before submitting; add a test in
`plugin-tests` for any compiler-plugin change. See `CLAUDE.md` for how to add a constraint.

## Releasing

Fully automatic, with **calendar versioning** (`YYYY.MM.MICRO`, UTC, no zero padding): the first release of
December 2026 is `2026.12.0`, the next `2026.12.1`, and the first of January is `2027.1.0`.
`.github/workflows/release.yml` runs on every push to `main` that changes more than docs. It looks at the
existing GitHub Releases to pick the next micro number for the current month, then builds and tests,
publishes all four modules to GitHub Packages, and creates the tag and a GitHub Release (with generated
notes, the Kotlin version it was built for, and the jars). The version is injected on the runner only;
`fieldvalidator` in `gradle/libs.versions.toml` stays a development placeholder and nothing is committed back.
Docs-only pushes (`*.md`, `docs/`, `LICENSE`) do not release; a README change instead rebuilds the documentation
site (`.github/workflows/docs.yml`: one page per README section, MkDocs Material, GitHub Pages; enable it once under
Settings > Pages > Source: GitHub Actions). You can also run the workflow by hand from the Actions tab.

It needs **no secrets** for that (built-in `GITHUB_TOKEN`) and is free on a public repository with GitHub-hosted
runners. The IntelliJ plugin zip and `updatePlugins.xml` are attached to every GitHub Release too, which makes the
releases an IntelliJ plugin repository (see [IntelliJ plugin](#intellij-plugin-suggested-automatically)). `./gradlew publishToMavenLocal` checks the
artifacts and POM metadata locally.

**GitHub is the publishing channel**: everything above needs no account or secret. Three optional registries switch on
by themselves if their repository secrets are ever added (Settings > Secrets and variables > Actions); without them
the steps are skipped:

| Destination | Secrets | What it gives users |
|---|---|---|
| Maven Central | `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` (a Central Portal user token), `SIGNING_KEY` (ASCII-armored GPG private key), `SIGNING_KEY_PASSWORD` | the libraries without an extra repository or token |
| Gradle Plugin Portal | `GRADLE_PUBLISH_KEY`, `GRADLE_PUBLISH_SECRET` | `plugins { id(...) }` without `pluginManagement` repositories |
| JetBrains Marketplace | `JETBRAINS_MARKETPLACE_TOKEN`; optional signing: `PLUGIN_SIGNING_CERTIFICATE_CHAIN`, `PLUGIN_SIGNING_PRIVATE_KEY`, `PLUGIN_SIGNING_PASSWORD` | one-click install from the required-plugin prompt |

The Marketplace needs the plugin uploaded once by hand (it reviews new plugins) before the token can publish updates.

## License

Apache-2.0, see [LICENSE](LICENSE).
