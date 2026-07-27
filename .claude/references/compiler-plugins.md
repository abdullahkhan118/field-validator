# Compiler plugins in this project

This document explains `:compiler-plugin` and `:compiler-plugin-gradle` — the two modules that
make `User(...)` construction automatically throw on invalid data, with zero boilerplate in
`User.kt` itself. If you're touching either module, or wondering why they exist instead of just
extending `:processor` (the KSP module), read this first.

Looking to apply this same injection pattern somewhere else — a top-level `val`/`var`, or a
function's parameters? See [`ir-extension-patterns.md`](ir-extension-patterns.md) instead; it
picks up from here.

Trying to trace *when* each function in this plugin actually runs — build time vs. compile time,
and in what order relative to KSP? See
[`compiler-plugin-execution-flow.md`](compiler-plugin-execution-flow.md).

Starting a *new* annotation processor, IR extension, or FIR checker from scratch (in this project
or another one)? [`writing-compiler-extensions.md`](writing-compiler-extensions.md) is the
from-zero how-to guide, independent of this project's validation-specific use case.

## The problem these modules solve

`:processor` (a KSP `SymbolProcessor`) reads the `@Range`/`@Pattern`/`@Distinct`/etc. annotations
on a class's properties and generates a `<ClassName>Validator` object with a `validate` function
that throws on the first violated constraint. That part works well — but KSP is **strictly
additive**: it can only generate brand-new files, never modify the class it read the annotations
from. So on its own, KSP gets you exactly one file (`UserValidator.kt`) and nothing that actually
*calls* it — every caller would need to remember to write `UserValidator.validate(user)` after
constructing a `User`, or add `init { UserValidator.validate(this) }` to `User` itself by hand.
Forgettable, and nothing catches the omission at compile time.

`:compiler-plugin` closes that gap: it's a real Kotlin compiler plugin that finds every class
with a matching generated `<ClassName>Validator` and mutates its primary constructor to append a
call to `<ClassName>Validator.validate(this)` — automatically, with no line for you to remember
to write.

## Why this needed a compiler plugin instead of "just KSP"

We went through this reasoning at length before building it; the short version:

| Approach | Can it modify `User`'s own body? |
|---|---|
| KSP | No — additive only, by design (same restriction Java's APT and KAPT have) |
| A spec/interface (`UserSpec` read by KSP, `User` fully generated) | Technically yes, but `User` stops being something you write by hand, and anyone typing a parameter as `UserSpec` loses `copy()`/`componentN()`/destructuring/etc. — a real footgun. Rejected for that reason. |
| Post-compile bytecode weaving (ASM/ByteBuddy) | Yes, but at the `.class` level — needs annotations to have `BINARY`/`RUNTIME` retention (ours are `SOURCE`), and is generally low-level/fragile to maintain. |
| **A real compiler plugin (FIR/IR)** | **Yes** — an `IrGenerationExtension` runs after full resolution but before bytecode emission, directly on the compiler's in-memory IR tree for the actual class. This is what we built. |

## The two-module split, and why it's two modules

- **`:compiler-plugin`** — the actual plugin `kotlinc` loads. Depends on
  `kotlin-compiler-embeddable` (`compileOnly` — it's provided by the compiler at runtime, never
  bundled into our jar). Contains:
  - `ValidatedCompilerPluginRegistrar` — the `META-INF/services`-discovered entry point (same
    idea as `:processor`'s `ValidatorProcessorProvider`, different registration interface).
  - `ValidatedIrGenerationExtension` — the actual IR mutation logic. Read its KDoc first; it's
    the part worth understanding deeply if you're extending this.
  - `ValidatedFirCheckers.kt` — a separate concern from everything above: a FIR checker that
    reports a compile-time error when a constraint annotation (`@Range`, `@Pattern`, `@Distinct`)
    is applied to a property of the wrong type (e.g. a numeric `@Range` on a `String`). This
    doesn't inject or generate anything — it only makes an existing mistake fail loudly, at the
    right source location, instead of surfacing as a confusing error inside the KSP-generated
    file. See its own KDoc for why this specifically needed FIR rather than KSP or IR, and
    [`writing-compiler-extensions.md`](writing-compiler-extensions.md) for how the diagnostic/
    renderer-registration machinery works in general.

- **`:compiler-plugin-gradle`** — a *Gradle* plugin (`KotlinCompilerPluginSupportPlugin`) that
  tells Gradle's Kotlin support "add `:compiler-plugin`'s jar to `kotlinc`'s plugin classpath for
  this module." It depends on `kotlin-gradle-plugin-api`, not `kotlin-compiler-embeddable` — it
  runs in the Gradle daemon while evaluating build scripts, not inside the compiler. Keeping it
  separate means consuming a compiler plugin doesn't drag the (large) compiler-internals jar into
  every module's build-script classpath.

This mirrors how `kotlinx.serialization`, `kotlin-parcelize`, and every other real Kotlin compiler
plugin is structured — it's not an idiosyncrasy of this project.

## What `ValidatedIrGenerationExtension` actually does

In short: for *every* class in the module, try to resolve a same-named `<ClassName>Validator` in
the same package (already compiled by the time this runs — KSP's `kspKotlin` task feeds its
generated sources into this same `compileKotlin` invocation's source set, before IR generation
happens). If one resolves, append one IR statement — `<ClassName>Validator.validate(this)` — to
the end of its primary constructor body. That position is exactly where a hand-written trailing
`init { ... }` block's statements would sit, since Kotlin lowers `init` blocks and
constructor-parameter property assignments into the primary constructor's body in declaration
order.

There's deliberately no annotation check anywhere in this plugin (see "How it decides which
classes to touch" in `ValidatedIrGenerationExtension`'s own KDoc for the earlier `@Validated`
design this replaced, and why it was dropped). The plugin doesn't need to know *why* a class has
a validator — only *whether* one exists — so "does `referenceClass` resolve something?" is both
the detection mechanism and the only one that can never disagree with what `:processor` actually
generated.

It deliberately does **not** reimplement any constraint-checking logic. `:processor` owns "what
the checks are, and which classes get one"; this plugin owns "make sure they run." Don't blur that
line — if you're tempted to add IR-level checks here, that logic almost certainly belongs in
`:processor` instead, with this plugin staying a thin "make sure `validate()` gets called" layer.

### If you need to extend the IR logic

The whole implementation lives in `ValidatedIrGenerationExtension.injectValidationCall`. Common
things you might want to change:

- **Different injection point** (e.g. run validation *first* instead of last): move where
  `body.statements.add(validateCall)` inserts relative to the existing statements — `add(0, ...)`
  for "run before anything else," though note the constructor parameters aren't yet assigned to
  fields at that point if you go that route.
- **Change which classes qualify**: since detection is purely "does `<ClassName>Validator`
  resolve," changing which classes get a validator injected means changing which classes
  `:processor` *generates* one for (`ValidatorProcessor.hasConstraintAnnotatedProperty`) — not
  anything in this plugin.
- **Support validating a different function shape**: the lookup of the `validate` function by
  name (`"validate"`) and single value-parameter assumption both live in `injectValidationCall` —
  update both if `:processor`'s generated `Validator` interface shape ever changes.

## Why the generated validator can't be called from anywhere except this plugin

`ValidatorProcessor.generateValidator` marks the generated object `private` — Kotlin's file-scoped
visibility for top-level declarations. Since `UserValidator` lives in its own generated file
(`UserValidator.kt`), that visibility modifier means **no other file, including `User.kt` itself,
can call `UserValidator.validate(...)` directly** — try writing that call by hand anywhere and the
Kotlin compiler rejects it with "cannot access '...': it is private in file."

This looks like it should conflict with what `:compiler-plugin` does — doesn't it also need to
call `UserValidator.validate(this)`? It doesn't conflict, for a reason worth understanding
precisely: **`private` is a source-level call-resolution rule enforced by the frontend, not a
property of the compiled declaration itself.** By the time `:compiler-plugin`'s
`IrGenerationExtension` runs, frontend resolution (and its visibility checking) has already
finished — the plugin isn't writing Kotlin *source* that needs to resolve through the normal
name-lookup-plus-visibility-check pipeline; it's constructing an `IrCall` directly against an
already-resolved `IrClassSymbol`/`IrSimpleFunctionSymbol`, obtained via `IrPluginContext
.referenceClass`. That's a different code path entirely from "the user wrote `Foo.bar()` and the
compiler needs to decide if that's allowed" — there's no allowed/disallowed check to bypass,
because there's no source-level reference being resolved at all.

Practically, this means:

- Any other hand-written Kotlin code in the project — including `User.kt` itself — **cannot**
  call `UserValidator.validate(...)` directly; the only path to it is the constructor call this
  plugin injects.
- `:compiler-plugin` **can** still call it, because it isn't going through that source-level path.
- This is not a JVM-bytecode-level guarantee. Kotlin's top-level `private` is enforced by the
  Kotlin compiler for other Kotlin call sites; it doesn't claim to defend against, say, Java
  interop or reflection deliberately reaching into the class. For this project's purpose (stop
  other developers from accidentally or casually calling the generated validator directly), that
  Kotlin-compiler-level enforcement is the actual goal, not a JVM-hardened security boundary.

## The local mavenLocal workflow (read this before your build fails mysteriously)

Gradle's subplugin mechanism (`KotlinCompilerPluginSupportPlugin.getPluginArtifact()`) resolves
the compiler-plugin jar as a normal dependency coordinate (`group:artifact:version`) — it has no
concept of `project(":compiler-plugin")`. Since this project has never been published anywhere
real, both `:compiler-plugin` and `:compiler-plugin-gradle` must be published to your local Maven
repository (`~/.m2`) before `:sample` (or anything else applying
`id("io.github.abdullahkhan118.fieldvalidator")`) can resolve them:

```sh
./gradlew --configure-on-demand :compiler-plugin:publishToMavenLocal :compiler-plugin-gradle:publishToMavenLocal
```

**Why `--configure-on-demand` is required here, specifically**: without it, Gradle configures
*every* project's build script before running *any* task — including `sample/build.gradle.kts`,
which references the not-yet-published plugin id and fails immediately, even though you only
asked to run tasks in `:compiler-plugin`/`:compiler-plugin-gradle`. `--configure-on-demand` tells
Gradle to only configure the projects the requested tasks actually need, sidestepping the
chicken-and-egg entirely.

You only need to re-run the publish step when you change code in `:compiler-plugin` or
`:compiler-plugin-gradle` themselves — everyday work in `:annotations`/`:processor`/`:sample`
doesn't require it.

## Gotchas hit building this (so you don't have to rediscover them)

- **`ClassId` lives in `org.jetbrains.kotlin.name`**, not `org.jetbrains.kotlin.ir` — easy to
  guess wrong.
- **`DeclarationIrBuilder` lives in `org.jetbrains.kotlin.backend.common.lower`**, not
  `org.jetbrains.kotlin.ir.builders` (that package holds the free functions like `irCall`/`irGet`/
  `irGetObject`, but not the builder class itself).
- If you're unsure where a compiler-internal class lives, don't guess — unzip the resolved
  `kotlin-compiler-embeddable` jar and grep it:
  ```sh
  JAR=$(find ~/.gradle/caches -iname "kotlin-compiler-embeddable-*.jar" | head -1)
  unzip -l "$JAR" | grep -E "/YourClassName\.class$"
  ```
- **`CompilerPluginRegistrar` and its `supportsK2`/`registerExtensions` require
  `@OptIn(ExperimentalCompilerApi::class)`** — this API genuinely has no stability guarantee
  across Kotlin versions; a Kotlin version bump may require adjustments here.
- **`IrClass.declarations` and `IrClassSymbol.owner` require
  `@OptIn(UnsafeDuringIrConstructionAPI::class)`** — safe for us specifically because
  `IrGenerationExtension` runs after the whole module's IR is fully built (see the KDoc on
  `ValidatedIrGenerationExtension` for the fuller reasoning); don't assume that opt-in is
  automatically safe in a different kind of extension that might run *during* IR construction.
- **`compiler-plugin-gradle` needs `-Xskip-metadata-version-check`.** `java-gradle-plugin`
  implicitly depends on `gradleApi()`, which bundles whatever Kotlin stdlib/reflect ships with
  your installed Gradle distribution — on Gradle 9.4 that's newer (metadata version 2.3.0) than
  this project's own Kotlin (2.0.21, which only reads up to metadata version 2.1.0) without that
  flag. If you bump the Gradle wrapper/distribution version, you may need to revisit whether this
  flag is still necessary.
- **A version is required on the plugin id in `sample/build.gradle.kts`**
  (`id("io.github.abdullahkhan118.fieldvalidator") version "0.1.0"`), even though the module's
  `group`/`version` are already set via the root `build.gradle.kts`'s `allprojects` block — Gradle
  only waives the version requirement for plugins resolved from an *included build*, not a plugin
  repository (which is what `mavenLocal()` is, here).

## Debugging tip: seeing the injected code

There's no KotlinPoet-style textual output to read for this plugin the way there is for
`:processor`'s generated `.kt` files — IR is a binary tree, not text. The most direct sanity check
is behavioral: construct an invalid instance of a class with a constraint-annotated property and
confirm it throws with no explicit `validate()` call anywhere in the calling code (see
`sample/src/main/kotlin/.../Main.kt` and `UserValidatorTest.kt` for exactly this pattern) — and
also confirm you *cannot* write `UserValidator.validate(...)` directly anywhere else and have it
compile, per the `private`-visibility section above.

To confirm at the bytecode level, `javap -c -p` on the compiled `User.class` shows the injected
call plainly, right after the field assignments and before the constructor returns:

```
public io.github...sample.User(java.lang.String, java.lang.String, int, java.lang.String);
  Code:
     ...
     23: aload_0
     24: aload_1
     25: putfield      #25    // Field name:Ljava/lang/String;
     ...                      // (the rest of the constructor-parameter field assignments)
     44: getstatic     #39    // Field .../UserValidator.INSTANCE:Lio/.../UserValidator;
     47: aload_0
     48: invokevirtual #43    // Method .../UserValidator.validate:(Lio/.../User;)L.../ValidationResult;
     51: pop
     52: return
```

That's exactly the shape this plugin is meant to produce: `UserValidator.validate(this)`, called
once every constructor-parameter field has been assigned, with the return value discarded (`pop`)
since the constructor doesn't need it — `validate` communicates failure via throwing, not via its
return value.

## Further reading

JetBrains doesn't publish a stable, versioned API reference for the FIR/IR compiler-plugin
surface the way it does for kotlinlang's language docs — which is exactly why this project's own
gotchas list above includes "unzip the compiler jar and grep it" as a real, expected step, not a
last resort. The sources below are the ones actually worth starting from; treat anything else you
find (blog posts, Stack Overflow answers) as possibly stale, since this API has changed shape
significantly across Kotlin versions (most recently the K1→K2 transition).

- [`kotlinlang.org/docs/ksp-overview.html`](https://kotlinlang.org/docs/ksp-overview.html) — the
  official KSP docs, for the `:processor` side of this project's design (not the compiler-plugin
  side, but essential context for the "KSP owns checks, compiler plugin owns wiring" split).
- [`github.com/google/ksp`](https://github.com/google/ksp) — KSP's own source and issue tracker.
- [`github.com/JetBrains/kotlin`](https://github.com/JetBrains/kotlin) — the compiler itself.
  There is no separate published Javadoc/KDoc site for its internals; reading the source directly
  (or the jar, as this project's gotchas section describes) is the normal way to find exact
  package locations and method signatures for FIR/IR types.
- [`github.com/JetBrains/kotlin-compiler-plugin-template`](https://github.com/JetBrains/kotlin-compiler-plugin-template) —
  JetBrains' own minimal example project wiring up a `CompilerPluginRegistrar` + Gradle subplugin,
  the same two-module shape this project's `:compiler-plugin`/`:compiler-plugin-gradle` follow.
- [`github.com/Kotlin/KEEP`](https://github.com/Kotlin/KEEP) — Kotlin Evolution and Enhancement
  Proposals; searching it for "compiler plugin" or "IR" surfaces the design discussions behind
  several of the APIs used here, which is often more informative than any single doc page.
