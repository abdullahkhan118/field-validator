# Making invalid objects impossible: a Kotlin compiler plugin, from KSP to IR

*Draft for publication with the first field-validator release.*

I wanted one guarantee: **an instance of a class can never exist with invalid field values.**
Not "validate it before saving", not "call `validate()` after construction". Never exist.

```kotlin
class User(
    @Pattern("[A-Za-z ]{2,32}") private val name: String,
    @Range(min = 18, max = 150) val age: Int,
)
```

Here is how I got there, and why it took three designs.

## Attempt 1: KSP

KSP is the obvious tool: annotation in, generated code out. The processor generated a
`UserValidator` object with a `validate(user)` function. It worked, but:

1. Someone has to call `validate()`. Forget once and an invalid `User` exists.
2. `UserValidator` is a *different class*. It reads `user.name`, so a `private val name` does not compile.

KSP can only add new files. It cannot put code inside `User`.

## Attempt 2: KSP + an IR plugin

The next step was a compiler plugin that appended `UserValidator.validate(this)` to every
constructor. That fixed the forgotten call, but the private-property problem stayed: the generated
validator still lived outside the class.

## Attempt 3: IR only

Drop KSP. A compiler plugin has two phases that matter:

- **FIR** (the frontend) reports errors with real source positions: a regex that does not compile,
  `min > max`, an empty `@Distinct`, `@Range` on a `String`. These are errors at the annotation, like any Kotlin error.
- **IR** (the backend) inserts the checks into the class itself, so private properties are no problem.

## The spike that changed the design

My first IR version appended checks to the end of the primary constructor. Before building the whole
thing I wrote throwaway tests (with `kotlin-compile-testing`) for the four risky questions.

1. *Are `SOURCE`-retention annotations visible in IR?* Yes, on the parameter, the property and the field,
   and K2 mirrors a parameter annotation onto the property, so you must de-duplicate.
2. *Does kotlinx.serialization run the primary constructor when decoding?* **No.** It generates a
   synthetic constructor that never calls the primary one. `Json.decodeFromString<User>("""{"age":7,...}""")` happily built an invalid user.
3. *Value classes?* Statements appended to the constructor body never ran. An `init {}` block does.
4. *Which plugin runs first?* IR extensions run in registration order, and the serialization plugin
   only creates its constructor body in its own IR extension. If I run first, it copies my `init` block.
   If it runs first, the constructor exists and I can append to it.

The answer is a hybrid that works in either order: one synthetic `init` block that reads the backing
fields (covers the primary constructor, `copy()`, secondary constructors, value classes and decoding
when we run first), plus appending the same checks to serialization's constructor when it already
exists. Plain constructor parameters are checked before any field is assigned. Tests run both plugin
orders, and the sample app tests both application orders through the real Gradle plugin.

## Things I got wrong on the way

- `Double.MIN_VALUE` is the smallest *positive* double, so `@Range(max = 5.0)` rejected negatives.
- A data class `copy()` carries the annotations on its synthesized parameters; my first FIR checker reported them as misplaced constraints.
- `*.jar` in `.gitignore` also ignored `gradle-wrapper.jar`, so a fresh clone could not build.

## Design choices

- `null` passes every constraint: constraints describe the value when there is one.
- Error messages name class, property and constraint, never the value: values like e-mail addresses are personal data and end up in logs.
- Fail fast for now. `ValidationException` already carries a list, so collecting every violation can come later.
- Honest limits: Java reflection, `Unsafe`, Gson and other deserializers that skip constructors bypass any constructor check. Compiler plugins are version-locked, so each release targets exactly one Kotlin minor (the first: 2.5.x), JVM only.

## Try it

```kotlin
plugins {
    kotlin("jvm") version "2.5.0"
    id("io.github.abdullahkhan118.fieldvalidator") version "2026.12.0"
}
```

Source and README: https://github.com/abdullahkhan118/field-validator
