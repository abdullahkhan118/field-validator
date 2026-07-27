# Extending IR injection beyond class constructors

`compiler-plugins.md` covers *why* this project has a compiler plugin and how the class-
constructor case (`ValidatedIrGenerationExtension`) is built. This document is the narrower
follow-up: **how would you apply the same "find declarations, inject a validation call" pattern
to top-level (global) variables and to function parameters**, since those are structurally
different declarations from a class constructor and need different injection points.

For *when* each step below actually executes relative to Gradle, KSP, and the rest of `kotlinc`'s
own phases, see [`compiler-plugin-execution-flow.md`](compiler-plugin-execution-flow.md).

Everything in the "Class constructors" section below is what's actually implemented and verified
in this repo. Everything after that (global variables, function parameters) is a design guide for
*if you build it* — read it as "here's exactly how to approach this and what to watch out for,"
not as a description of existing code.

## The general recipe, restated

Every case here follows the same three steps:

1. **Find the declarations you care about** — walk `IrModuleFragment.files`, recursing into
   `IrDeclarationContainer.declarations`, filtering to the specific IR node type
   (`IrClass`/`IrProperty`/`IrSimpleFunction`). How you then decide "does this one qualify" is a
   real design choice, not a formality — see the note at the end of this section.
2. **Find or build the check to run** — ideally by resolving a KSP-generated sibling declaration
   (keeps "what the checks are" owned by KSP, "make sure they run" owned by the compiler plugin —
   see `compiler-plugins.md`'s "What this deliberately does NOT do" section for why that split
   matters).
3. **Insert an `IrCall` at the right point** in the target's IR body — where "right point" differs
   by declaration kind, covered case-by-case below.

**On step 1's "does this one qualify" question**: the class-constructor case below settled on
"try to resolve a same-named `<ClassName>Validator`; if it resolves, this class qualifies" rather
than checking for a marker annotation (`hasAnnotation(FqName(...))`) — see `compiler-plugins.md`'s
"How it decides which classes to touch" for why a separate marker annotation turned out to be a
real liability (it could silently disagree with whether the class actually had anything to check).
That same "does a matching generated sibling exist" trick is worth reaching for again for
properties/functions too, rather than defaulting to a marker-annotation check out of habit.

## Class constructors (implemented, see `ValidatedIrGenerationExtension`)

- **Declarations**: `IrClass`, found via `IrDeclarationContainer.declarations.filterIsInstance<IrClass>()`.
- **Qualification check**: does `pluginContext.referenceClass(ClassId(...))` resolve a same-named
  `<ClassName>Validator` in the same package? No annotation check involved at all.
- **Injection point**: the end of `irClass.primaryConstructor!!.body`'s statement list — after
  every constructor-parameter field assignment (and any hand-written `init` blocks), which is why
  appending (not inserting at a fixed index) gives correct "validate once everything's assigned"
  semantics.
- **The check**: `<ClassName>Validator.validate(this)`, an already-KSP-generated function on an
  object in the same package.

## Global (top-level) variables

Top-level `val`/`var` declarations are represented in IR as `IrProperty`, found directly in an
`IrFile`'s `declarations` (same container-walk as classes — just filter to `IrProperty` instead
of `IrClass`). The tricky part is that **`val` and `var` need genuinely different approaches**,
because only `var` has a setter to inject into.

### `var` — inject at the *start* of the generated setter

A top-level `var` compiles to a backing field plus a synthetic getter/setter pair, exposed on
`IrProperty.setter` as an `IrSimpleFunction`. Unlike the constructor case (validate *after*
assignment, since the field's already set by then), here you want to validate *before* the bad
value ever gets stored — so the check goes at the **front** of the setter's body, not the end:

```kotlin
private fun injectSetterValidation(property: IrProperty, pluginContext: IrPluginContext) {
    val setter = property.setter ?: return  // no setter means it's a `val` — see below instead
    val body = setter.body as? IrBlockBody ?: return
    val incomingValue = setter.valueParameters.singleOrNull() ?: return  // conventionally named "value"

    val builder = DeclarationIrBuilder(pluginContext, setter.symbol)
    val checkCall = builder.irCall(/* resolve your validator function's symbol */).apply {
        // Pass the incoming value being assigned, not `this` — there's no instance here at all,
        // this is a top-level property, not a class member.
        putValueArgument(0, builder.irGet(incomingValue))
    }

    // Insert at index 0: this must run BEFORE `field = value`, so an invalid assignment never
    // actually lands in the backing field.
    body.statements.add(0, checkCall)
}
```

The KSP side would need a matching change too: instead of generating a `<ClassName>Validator`
object (which only makes sense for a class with named fields), you'd generate a plain function
taking the value and its declared name as arguments — something like
`fun validateGlobalIntRange(value: Int, name: String, min: Int, max: Int)` — since a top-level
property doesn't have "fields" to report violations against, just itself.

### `val` — no setter exists; validate the initializer once, at file load

A top-level `val` has no setter — it's assigned exactly once, when the containing file's static
initializer runs. In IR, that's not a statement list you can append to the way a constructor body
is; the initializer expression lives on `IrField.initializer` (an `IrExpressionBody`, holding a
single expression, not a block of statements). To validate a `val`'s initializer, you'd need to
**replace** that expression with a wrapping one that checks the value and then yields it, e.g.
conceptually:

```kotlin
property.backingField?.let { field ->
    val originalInitializer = field.initializer?.expression ?: return@let
    field.initializer = pluginContext.irFactory.createExpressionBody(
        builder.irBlock {
            val temp = irTemporary(originalInitializer)
            +checkCallReferencing(temp)
            +irGet(temp)
        }
    )
}
```

This is meaningfully more involved than every other case in this document (rewriting an
`IrExpressionBody`'s single expression into a block that evaluates the original value once, checks
it, then yields it) — call this out explicitly if you're the one implementing it, since it's easy
to get the "evaluate once" part wrong (naively checking `originalInitializer` and separately
*returning* `originalInitializer` would evaluate the initializer expression twice, which is wrong
if it has side effects).

## Function parameters

For a function like `fun greet(@Pattern(regex = "...") name: String)`, the natural injection point
is the **start** of the function's own body — before any of the function's own logic runs, so a
bad argument never gets used.

```kotlin
private fun processFunction(function: IrSimpleFunction, pluginContext: IrPluginContext) {
    val body = function.body as? IrBlockBody ?: return
    val builder = DeclarationIrBuilder(pluginContext, function.symbol)

    // Insert in reverse parameter order so repeated `add(0, ...)` calls end up producing checks
    // in the same left-to-right order the parameters were declared in.
    function.valueParameters.filter { it.hasAnnotation(FqName(PATTERN_FQN)) }
        .reversed()
        .forEach { parameter ->
            val checkCall = builder.irCall(/* resolve your check function's symbol */).apply {
                putValueArgument(0, builder.irGet(parameter))
            }
            body.statements.add(0, checkCall)
        }
}
```

Two design questions worth resolving deliberately before building this, rather than improvising
mid-implementation:

1. **Where does the check logic come from?** The class-constructor case reuses a KSP-generated
   `<ClassName>Validator` — the consistent equivalent here is KSP generating one small validator
   function per annotated parameter (or per function), keeping the "KSP owns checks, compiler
   plugin owns wiring" split intact. The simpler-but-more-coupled alternative is building the
   `if (...) throw ...` checks directly in IR inside the compiler plugin, skipping KSP entirely
   for this case — tempting because function-parameter constraints are usually simpler than a
   whole class's field set, but it means constraint logic now lives in two places (class fields
   in `:processor`, function parameters in `:compiler-plugin`) rather than one.
2. **What about parameters with default values, or lambdas/inline functions?** A parameter using
   its default value never shows up as an explicit argument at the call site, but it still needs
   validating if the annotation is meant to hold *always* — which means you're validating the
   parameter's value inside the callee (as sketched above), not the arguments at each call site.
   That's exactly what the sketch above does (inject inside the function being called, not at
   each call site) — but it's worth being deliberate about this being *why*, so a future change
   doesn't accidentally flip to call-site injection and silently stop covering default-valued
   arguments.

## Where to look for API details

Everything above uses the same IR types and builder functions as `ValidatedIrGenerationExtension`
already does (`IrDeclarationContainer`, `DeclarationIrBuilder`, `irCall`/`irGet`/`irGetObject`,
`hasAnnotation`). If you need a class or function whose package you're unsure of, don't guess —
unzip the resolved `kotlin-compiler-embeddable` jar and grep it, exactly as described in
`compiler-plugins.md`'s "Gotchas hit building this" section:

```sh
JAR=$(find ~/.gradle/caches -iname "kotlin-compiler-embeddable-*.jar" | head -1)
unzip -l "$JAR" | grep -E "/YourClassName\.class$"
```

## Further reading

See `compiler-plugins.md`'s own "Further reading" section for the general set of sources
(`kotlin-compiler-plugin-template`, the `kotlin` repo itself, KEEP). One more worth calling out
specifically for the *property setter* / *IrExpressionBody* material above:

- [`github.com/JetBrains/kotlin`](https://github.com/JetBrains/kotlin) — search the repo itself
  for `IrProperty`, `IrField`, and `IrExpressionBody` usages inside the compiler's own built-in
  lowering passes (e.g. under `compiler/ir/backend.common/src`). Seeing how the compiler's own
  code reads/rewrites these types is the most reliable way to confirm the sketches above are
  shaped correctly, since (as noted above) there's no separate stable API reference to check
  against.
