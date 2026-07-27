# Compiler plugin execution flow

This document traces, in order, exactly which function runs when — from `./gradlew build` down
to the injected bytecode landing in `User.class`. Read `compiler-plugins.md` first for *why* this
plugin exists; this doc is the *when/what-calls-what* companion to it.

There are two completely separate processes involved, running at two different times, and it's
easy to conflate them:

- **Gradle daemon, build-script evaluation time** — `FieldValidatorGradlePlugin` runs here. It
  never touches Kotlin source code or IR; it only decides "add this jar to `kotlinc`'s classpath."
- **`kotlinc` compiler process, actual compilation time** — `ValidatedCompilerPluginRegistrar`
  and `ValidatedIrGenerationExtension` run here, once per module compilation (`:sample:compileKotlin`
  and `:sample:compileTestKotlin` are two separate runs of everything below).

## Phase 1 — Gradle evaluates `sample/build.gradle.kts` (once, in the Gradle daemon)

1. `plugins { id("io.github.abdullahkhan118.fieldvalidator") version "0.1.0" }` resolves the
   plugin marker artifact from `mavenLocal()` (see `compiler-plugins.md`'s mavenLocal section),
   which points Gradle at `FieldValidatorGradlePlugin`.
2. **`FieldValidatorGradlePlugin.apply(target: Project)`** runs. It's a no-op (`= Unit`) —
   applying the plugin id is itself the signal the Kotlin Gradle plugin needs to start asking
   this class questions (steps 3–6) for every compilation in this project.
3. For each Kotlin compilation in `:sample` (there are (at least) two: `main` and `test`), the
   Kotlin Gradle plugin calls **`isApplicable(kotlinCompilation)`**. We always return `true` —
   both `main` and `test` get the plugin, which is why constructing an invalid `User` throws
   correctly inside test code too, not just `src/main`.
4. For each applicable compilation, it calls **`applyToCompilation(kotlinCompilation)`**, which we
   answer with an empty options list (`project.provider { emptyList() }`) — we have no `-P
   plugin:...=...` style configuration to pass through.
5. It calls **`getCompilerPluginId()`** (`"io.github.abdullahkhan118.fieldvalidator.compilerplugin"`) —
   an internal key, unrelated to the Gradle plugin id from step 1, used to namespace any options
   (we have none) when invoking `kotlinc`.
6. It calls **`getPluginArtifact()`**, which returns the `SubpluginArtifact` coordinates for
   `:compiler-plugin`. The Kotlin Gradle plugin resolves that as a normal dependency (from
   `mavenLocal()`, same as the Gradle plugin itself) and adds it to a `kotlinCompilerPluginClasspath`
   configuration, then arranges to pass `-Xplugin=<resolved-jar-path>` to `kotlinc` when this
   compilation's `compileKotlin`/`compileTestKotlin` task actually runs.

Nothing above executes any of *our* validation-related code — it's pure "describe the plugin"
bookkeeping. No `.class` files exist yet, no source has been parsed.

## Phase 2 — KSP runs first, in its own separate compiler invocation

Before `kotlinc` runs the "real" compilation, Gradle runs the `kspKotlin`/`kspTestKotlin` task —
a distinct compiler invocation dedicated to annotation processing (see `:processor`'s own KDocs
for what happens inside it: `ValidatorProcessor.process()` finds classes with at least one
constraint-annotated property and writes `<ClassName>Validator.kt` into `build/generated/ksp/...`).
That generated directory is registered
as an extra source root for the *next* step, so by the time Phase 3 starts, `UserValidator.kt`
already exists on disk as an ordinary source file, indistinguishable from one you wrote by hand.

## Phase 3 — `kotlinc` actually compiles the module (once per compilation)

This is a single invocation of the Kotlin compiler over **both** `User.kt` and the KSP-generated
`UserValidator.kt` together, as one source set. Roughly, in order:

1. **Parsing.** Every `.kt` file (yours and KSP's) is parsed into the compiler's own AST.
2. **Plugin loading.** Because of `-Xplugin=<jar>` (wired in Phase 1), the compiler loads our jar
   and discovers **`ValidatedCompilerPluginRegistrar`** via the
   `META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar` file — the
   exact same `ServiceLoader` mechanism KSP itself uses to discover `ValidatorProcessorProvider`.
3. The compiler instantiates `ValidatedCompilerPluginRegistrar`, reads **`supportsK2`** (`true`,
   so it proceeds under the K2 frontend), then calls
   **`ExtensionStorage.registerExtensions(configuration)`**. Inside that function, our only line —
   `IrGenerationExtension.registerExtension(ValidatedIrGenerationExtension())` — hands the compiler
   an *instance* of our extension and says "call this later, once IR exists." Nothing about `User`
   or `UserValidator` has been looked at yet; this step only registers a callback.
4. **Frontend resolution (K2/FIR).** The compiler type-checks everything — `User`, `UserValidator`,
   all of `:annotations`/`:runtime` it depends on. This is where e.g. `UserValidator.validate`'s
   signature becomes known to the compiler, though our plugin doesn't hook into this phase at all
   (see `ir-extension-patterns.md` for why FIR wouldn't help us here anyway).
5. **fir2ir**: the resolved frontend representation is lowered into the IR tree — `IrModuleFragment`,
   `IrFile`s, `IrClass`es (including both `User` and `UserValidator`), with constructors already
   containing their "normal" statements (field assignments for constructor parameters, any
   hand-written `init` blocks — see `compiler-plugins.md` for how Kotlin lowers those into the
   primary constructor's body in declaration order).
6. **`IrGenerationExtension.generate(moduleFragment, pluginContext)` runs — this is where our
   `ValidatedIrGenerationExtension.generate` finally executes**, with the *entire* module's IR
   already built. Concretely, in order:
   - `generate` iterates `moduleFragment.files`, calling **`processContainer`** on each.
   - `processContainer` filters each container's declarations down to `IrClass`es and calls
     **`injectValidationCall`** on every one of them — then recurses into that same class (in
     case of nested classes). There's no annotation check here at all; see
     `compiler-plugins.md`'s "How it decides which classes to touch."
   - `injectValidationCall` itself is where the real filtering happens: it tries to resolve a
     same-named `<ClassName>Validator` for whatever class it was called with, and returns
     immediately (doing nothing) if that resolution fails — which is the normal, expected outcome
     for the vast majority of classes in the module (`UserValidator` itself, `String`, `Int`,
     third-party classes, ...) that were never generated a validator for in the first place.
   - For `User` specifically: `injectValidationCall` finds `User`'s primary constructor and its
     `IrBlockBody`, resolves the `UserValidator` class and its `validate` function (both already
     fully resolved IR declarations from step 5 — this is the payoff of KSP having run first, in
     Phase 2), builds an `IrCall` representing `UserValidator.validate(this)`, and appends it as
     the constructor body's last statement.
   - `injectValidationCall` *is* still called on `UserValidator` itself too (recall:
     `processContainer` calls it on every class, unconditionally) — it just does nothing there,
     since resolving `ClassId(..., "UserValidatorValidator")` fails (no such class exists), so
     `injectValidationCall` returns immediately. Only `User` actually gets mutated.
7. **Further IR lowering.** After all `IrGenerationExtension`s have run (there may be others besides
   ours — e.g. if `kotlinx.serialization`'s plugin is also active for this module), the compiler
   continues lowering the IR tree toward a JVM-bytecode-shaped form. Our injected `IrCall` is just
   an ordinary part of the tree at this point — nothing downstream treats it specially.
8. **Backend codegen.** The IR is emitted as `.class` files. `User`'s constructor bytecode now
   contains our injected call — verified for real in `compiler-plugins.md`'s "Debugging tip"
   section via `javap -c -p`.

## The one-sentence version

**Build time** (Gradle daemon, `FieldValidatorGradlePlugin`): *describe* the plugin so `kotlinc`
gets `-Xplugin=...`. **Compile time** (`kotlinc`, `ValidatedCompilerPluginRegistrar` →
`ValidatedIrGenerationExtension`): *after* KSP has already generated `UserValidator` and the
compiler has already built full IR for both classes, walk every class in the module and, for
whichever ones have a matching generated validator, splice in a call to it — once, per
compilation, per class.

## Further reading

See `compiler-plugins.md`'s "Further reading" section for general sources. Two more specifically
relevant to the *phase ordering* described above:

- [`kotlinlang.org/docs/ksp-overview.html`](https://kotlinlang.org/docs/ksp-overview.html) — for
  how `kspKotlin`'s separate compiler invocation (Phase 2 above) relates to the main
  `compileKotlin` task; KSP's own docs describe this two-pass structure from its side.
- [`github.com/JetBrains/kotlin-compiler-plugin-template`](https://github.com/JetBrains/kotlin-compiler-plugin-template) —
  its README walks through the same Gradle-plugin-describes / compiler-plugin-executes split
  covered in Phase 1 vs. Phase 3 above, for a minimal example rather than this project's.
