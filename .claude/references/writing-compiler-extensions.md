# Writing annotation processors, IR extensions, and FIR checkers

This project ended up using all three ways Kotlin lets you hook into compilation:
[`:processor`](#annotation-processors-ksp) generates code, [`ValidatedIrGenerationExtension`](#ir-extensions)
mutates already-typechecked code, and [`ValidatedFirCheckers.kt`](#fir-checkers) adds a custom
compile error. This is a from-scratch, general-purpose guide to each — not specific to
validation — for whenever you need to add a *fourth* kind of check/codegen to this project, or
want to build any of these from zero in a different project entirely.

If you just want to understand *this project's* existing extensions, read
[`compiler-plugins.md`](compiler-plugins.md), [`ir-extension-patterns.md`](ir-extension-patterns.md),
and [`compiler-plugin-execution-flow.md`](compiler-plugin-execution-flow.md) instead — those are
about *what we built*; this doc is about *how to build one of these from a blank file*.

## Which one do you actually need?

| You want to... | Use |
|---|---|
| Generate a brand-new file (a companion object, a builder, a mapper) from annotations | **Annotation processor (KSP)** |
| Add/mutate executable code in a declaration that already fully exists and type-checks | **IR extension** |
| Report a custom compile *error or warning*, or make a name resolve that nothing declares in source | **FIR extension** (checker, or declaration generator) |

They compose: a KSP processor and an IR extension commonly work together (ours does) — KSP
generates the "what," IR wires up the "when it runs." A FIR checker is usually a fully separate,
additive concern (it doesn't need the other two to exist).

---

## Annotation processors (KSP)

### What it is

A `SymbolProcessor` that KSP feeds every top-level and nested declaration in the compilation (via
a `Resolver`), during a dedicated compiler pass that runs *before* the main compilation — its
output becomes ordinary source files, fed into the same `compileKotlin` invocation right alongside
your hand-written code (see `compiler-plugin-execution-flow.md`'s Phase 2 for the exact sequencing
in this project).

### Minimal skeleton

```kotlin
// 1. The processor itself
class MyProcessor(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger,
) : SymbolProcessor {
    override fun process(resolver: Resolver): List<KSAnnotated> {
        val symbols = resolver.getSymbolsWithAnnotation("com.example.MyAnnotation")
        val (valid, invalid) = symbols.partition { it.validate() }
        valid.filterIsInstance<KSClassDeclaration>().forEach { generate(it) }
        return invalid.toList()  // retry these next round
    }

    private fun generate(classDecl: KSClassDeclaration) {
        val fileSpec = FileSpec.builder(classDecl.packageName.asString(), "${classDecl.simpleName.asString()}Generated")
            // ... build the file with KotlinPoet ...
            .build()
        fileSpec.writeTo(codeGenerator, Dependencies(aggregating = false, classDecl.containingFile!!))
    }
}

// 2. The provider KSP discovers via ServiceLoader
class MyProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor =
        MyProcessor(environment.codeGenerator, environment.logger)
}
```

Plus a `META-INF/services/com.google.devtools.ksp.processing.SymbolProcessorProvider` file
containing your provider's fully-qualified name — this project's `:processor` module is the
concrete working example of every piece here.

### Gradle setup

- Your processor module: plain `kotlin("jvm")`, depending on `com.google.devtools.ksp:symbol-processing-api`
  and (usually) `com.squareup:kotlinpoet-ksp` for building the generated source with a real DSL
  instead of raw string concatenation.
- Consuming modules: apply `id("com.google.devtools.ksp")` and add `ksp(project(":your-processor"))`.

### The two lessons this project learned the hard way

1. **Match annotations by their resolved qualified name, never `annotation.shortName`** — an
   import alias (needed whenever two same-named annotations from different packages are mixed in
   one file) changes what `shortName` reads, but not what the annotation actually *is*. Resolve
   via `annotation.annotationType.resolve().declaration.simpleName`/`.qualifiedName` instead. See
   `ValidatorProcessor.resolveAnnotationName`.
2. **An annotation with no use-site target, `@field:`, and `@property:` are visible through
   different KSP handles** — `KSValueParameter.annotations` sees the first, `KSPropertyDeclaration.annotations`
   sees the other two. If your processor only checks one, it'll silently miss annotations written
   the other way. Merge both sources per property, as `ValidatorProcessor.generateValidator` does.

### If you need to scan by property, not by class annotation

`getSymbolsWithAnnotation` needs a specific annotation FQN up front — if your qualification rule
is "does this class have *any* property annotated with one of several possible annotations"
(this project's actual rule, since we dropped a single `@Validated` marker — see
`compiler-plugins.md`), use `resolver.getNewFiles()` and walk declarations yourself instead (not
`getAllFiles()` — that one isn't safe across multiple KSP rounds; see `ValidatorProcessor.process`'s
KDoc for exactly why).

---

## IR extensions

### What it is

An `IrGenerationExtension` that runs once per module compilation, *after* the entire module's IR
tree has already been built (post-FIR, post-fir2ir) but *before* it's lowered to bytecode. It
gets direct, mutable access to that tree — the same declarations your hand-written code compiled
into, not a copy.

### Minimal skeleton

```kotlin
// 1. The extension itself
class MyIrExtension : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        moduleFragment.files.forEach { file -> visit(file, pluginContext) }
    }

    private fun visit(container: IrDeclarationContainer, pluginContext: IrPluginContext) {
        container.declarations.filterIsInstance<IrClass>().forEach { irClass ->
            // ... inspect/mutate irClass here ...
            visit(irClass, pluginContext)  // recurse for nested classes
        }
    }
}

// 2. The registrar kotlinc loads
@OptIn(ExperimentalCompilerApi::class)
class MyCompilerPluginRegistrar : CompilerPluginRegistrar() {
    override val supportsK2 = true
    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        IrGenerationExtension.registerExtension(MyIrExtension())
    }
}
```

Plus a `META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar` file, and
a *separate* Gradle-facing module implementing `KotlinCompilerPluginSupportPlugin` so consumers
can apply it as `id("...")` — see `:compiler-plugin-gradle`'s `FieldValidatorGradlePlugin` for the
full working version, including the mavenLocal-publishing wrinkle documented in
`compiler-plugins.md`.

### Building an expression, concretely

Constructing `Foo.bar(this)` by hand, to append somewhere:

```kotlin
val fooSymbol = pluginContext.referenceClass(ClassId(packageFqName, Name.identifier("Foo"))) ?: return
val barSymbol = fooSymbol.owner.declarations.filterIsInstance<IrSimpleFunction>()
    .single { it.name.asString() == "bar" }.symbol

val builder = DeclarationIrBuilder(pluginContext, someContainingDeclaration.symbol)
val call = builder.irCall(barSymbol).apply {
    dispatchReceiver = builder.irGetObject(fooSymbol)       // the "Foo" part
    putValueArgument(0, builder.irGet(someValueToPassIn))   // the "(this)" part
}
```

`ValidatedIrGenerationExtension.injectValidationCall`'s KDoc has a full line-by-line table mapping
each of these calls to the literal Kotlin source fragment it reproduces — copy that pattern for
any new IR-building code; it makes the "what Kotlin would this be" question answerable at a
glance instead of requiring you to mentally simulate the builder calls.

### Where to look things up when you're not sure of a class's package

**Don't guess.** Unzip the resolved `kotlin-compiler-embeddable` jar and grep it — this is not a
fallback, it's the normal way to find exact package locations for this API, since there's no
separate published API reference to check against instead:

```sh
JAR=$(find ~/.gradle/caches -iname "kotlin-compiler-embeddable-*.jar" | head -1)
unzip -l "$JAR" | grep -E "/YourClassName\.class$"
```

Two real examples that would have saved real time if checked first instead of guessed:
`ClassId` lives in `org.jetbrains.kotlin.name`, not `org.jetbrains.kotlin.ir`; `DeclarationIrBuilder`
lives in `org.jetbrains.kotlin.backend.common.lower`, not `org.jetbrains.kotlin.ir.builders` (that
package holds the free functions like `irCall`/`irGet`/`irGetObject`, but not the builder class).

### Two opt-ins you'll likely need

- `@OptIn(ExperimentalCompilerApi::class)` — required on `CompilerPluginRegistrar` itself; this
  whole API area has no cross-version stability guarantee.
- `@OptIn(UnsafeDuringIrConstructionAPI::class)` — required for `IrClass.declarations`/
  `IrClassSymbol.owner`. It's guarding against reading a class's declarations *while its IR is
  still being built* — a real hazard elsewhere in the compiler, but not one `IrGenerationExtension`
  can hit, since it only runs once a module's IR is already fully built.

---

## FIR checkers

### What it is, and when you actually need one

A FIR extension participates in **type resolution itself** — the phase that runs before IR even
exists. Reach for this specifically when you need either:
- **A custom compile error/warning** attached to a real source location, for a rule the Kotlin
  language itself has no opinion about (ours: "this annotation's package doesn't match this
  property's type" — nothing in Kotlin knows that rule natively).
- **A synthetic declaration** that other code needs to be able to reference by name and have it
  type-check, even though nothing physically declares it in Kotlin source.

This is the least documented, most version-fragile of the three surfaces in this project — there
is no stable, versioned API reference for it at all (unlike KSP, which has real docs). Budget for
verifying every class location against the actual jar, the same way described in the IR section
above, and expect real iteration against actual compiler errors rather than getting it right blind
on the first attempt — that's exactly how `ValidatedFirCheckers.kt` was actually built.

### Minimal skeleton (a declaration checker reporting a custom error)

```kotlin
// 1. The diagnostic itself
private object MyErrors {
    val MY_CUSTOM_ERROR by error0<PsiElement>(SourceElementPositioningStrategies.DEFAULT)
}

// 2. Its rendered message — and the *only* place that message gets registered
private object MyErrorsRenderer : BaseDiagnosticRendererFactory() {
    override val MAP = KtDiagnosticFactoryToRendererMap("MyPlugin").apply {
        put(MyErrors.MY_CUSTOM_ERROR, "A human-readable explanation of what's wrong.")
    }
    init {
        RootDiagnosticRendererFactory.registerFactory(this)  // NOT `.INSTANCE.registerFactory` — see gotcha below
    }
}

// 3. The checker itself — one per declaration kind you care about
private object MyPropertyChecker : FirDeclarationChecker<FirProperty>(MppCheckerKind.Common) {
    override fun check(declaration: FirProperty, context: CheckerContext, reporter: DiagnosticReporter) {
        val source = declaration.source ?: return
        if (/* your condition is violated */ false) {
            reporter.reportOn(source, MyErrors.MY_CUSTOM_ERROR, context)
        }
    }
}

// 4. Registering the checker(s)
private object MyDeclarationCheckers : DeclarationCheckers() {
    override val propertyCheckers = setOf(MyPropertyChecker)
}

// 5. The FIR extension itself
private class MyFirCheckersExtension(session: FirSession) : FirAdditionalCheckersExtension(session) {
    override val declarationCheckers: DeclarationCheckers = MyDeclarationCheckers
}

// 6. The FIR-side registrar
class MyFirExtensionRegistrar : FirExtensionRegistrar() {
    override fun ExtensionRegistrarContext.configurePlugin() {
        MyErrorsRenderer  // force its `init` to run — see gotcha below
        +::MyFirCheckersExtension
    }
}
```

Then, in your existing `CompilerPluginRegistrar.registerExtensions` (the same one that registers
an `IrGenerationExtension`, if you have one):

```kotlin
FirExtensionRegistrarAdapter.registerExtension(MyFirExtensionRegistrar())
```

`:compiler-plugin`'s `ValidatedFirCheckers.kt` is the fully working, real version of every piece
above, plus a real `FirValueParameter` checker alongside the `FirProperty` one (for annotations
attached with no use-site target, which resolve differently than `@field:`-targeted ones — same
lesson as KSP's, independently rediscovered on the FIR side).

### Two gotchas that will cost you real debugging time otherwise

1. **`RootDiagnosticRendererFactory` is itself a Kotlin `object`.** From Kotlin code, reference it
   as `RootDiagnosticRendererFactory.registerFactory(...)`, not `RootDiagnosticRendererFactory.INSTANCE.registerFactory(...)`
   — `.INSTANCE` is the compiled Java-facing accessor, not something Kotlin-to-Kotlin code uses.
2. **Your renderer object's `init` block only runs once something touches it.** If nothing ever
   references your `...Renderer` object directly (our checker only references the diagnostic
   factory, `MyErrors`, not the renderer), its registration never happens, and your diagnostic
   reports with a blank/fallback message instead of your real one — while still correctly failing
   the build, which makes this an easy miss (things clearly work, just with unhelpful text). Force
   it to load explicitly, e.g. by referencing it as a no-op statement inside `configurePlugin()`,
   as step 6 above does.
3. **`@field:`-targeted annotations attach to the property's *backing field*, not the property.**
   Check `declaration.backingField?.annotations` in addition to `declaration.annotations` if you
   want to catch both — the third independent rediscovery of the exact same lesson KSP and IR
   each already had to learn for this project.

### Where the real complexity lives

Diagnostic-factory creation (`error0`, the whole `KtDiagnosticFactoryToRendererMap`/
`BaseDiagnosticRendererFactory`/`RootDiagnosticRendererFactory` chain) is the single most
elaborate piece of ceremony in this entire project's compiler-plugin work — considerably more
moving parts than either KSP or IR needed. If you're adding a *second* custom diagnostic, you
mostly just need another `by error0<PsiElement>(...)` entry and another `put(...)` call in the
existing renderer's `MAP` — you don't need to repeat the registration/force-load ceremony a second
time, since one renderer object can host as many diagnostics as you need.

---

## Further reading

See `compiler-plugins.md`'s own "Further reading" section for the general source list (the
`kotlin` and `ksp` repos, the official compiler-plugin template, KEEP). Nothing there is
FIR-diagnostic-specific because nothing authoritative and stable exists at that level of detail —
reading the compiler's own source for its *built-in* checkers (`compiler/fir/checkers/src`,
searching for existing `FirDeclarationChecker` subclasses) is the closest thing to a reference,
since it's real, working, currently-compiling code using the exact same API.
