# IntelliJ plugin: scope and plan

Status: **proposal, nothing built yet.** Goal of the plugin: **make everything the library does visible in the
editor**, because today the generated code exists only inside the compiler.

## 1. The problem, precisely

| What the library adds | In the compiler | In the IntelliJ editor today |
|---|---|---|
| Private `$validateConstructorProperties` / `$validateBodyProperties` declarations | FIR (frontend) | Not shown. IntelliJ loads only bundled compiler plugins, so our FIR extension never runs there. |
| Method bodies (the `checkRange(...)` calls) | IR (backend) | Never shown. IntelliJ does not build IR. |
| `init { this.$validate...() }` blocks | IR | Never shown. |
| Checks inserted into setters (including implicit ones) | IR | Never shown. |
| Checks at function and secondary-constructor entry | IR | Never shown. |
| Compile errors (bad regex, wrong type, `min > max`, ...) | FIR | Not shown live: they appear only when Gradle compiles. |

The Gradle build already writes the generated code, KSP-style, to `build/generated/field-validator/<compilation>/`:
readable Kotlin views labelled `[FIR]` / `[IR]` under `kotlin/`, and the compiler's raw dump under `ir/`. That works
with no install. The plugin turns it into an in-editor experience and fills the gap on live
diagnostics.

## 2. Two ways to get the generated code into the IDE

**A. Read what the compiler produced.** Show the listing/manifest the build wrote.
Always accurate (it is the compiler's output). Needs a build first and can be stale.

**B. Compute it from the source in the IDE.** Re-create the same output from PSI/Kotlin Analysis API using the
shared constraint table. Instant, works without building. Can drift from the compiler unless both use the same code.

**Recommendation: A first, then B on the same UI**, with a visible "matches last build / differs from last build"
indicator. A gives a trustworthy MVP in days; B removes the "build first" friction once the shared model exists.

## 3. Architecture

```
constraint-model   pure Kotlin, no compiler deps: ConstraintSpec table, argument validation, message text,
                   "generated code" renderer (the readable listing for a given class description)
compiler-plugin    FIR + IR; depends on constraint-model (currently the table lives inside it)
intellij-plugin    IntelliJ Platform plugin; depends on constraint-model; reads build output (A) and
                   computes from source (B)
```

- `ConstraintSpec.kt` and `Constraints.kt` already avoid compiler types except the IR decoding, so extracting
  `constraint-model` is mostly moving files. It becomes a published artifact (the compiler plugin resolves it
  transitively); the IDE plugin bundles it.
- The IDE plugin targets K2 only (K1 mode was removed in IntelliJ IDEA 2025.3) and must declare K2 compatibility
  for the Kotlin plugin extension points it uses.

## 4. Prerequisites in the compiler plugin (small branches, do first)

| # | Change | Why |
|---|---|---|
| P1 | Give generated statements the **annotation's source offsets** instead of `-1` | Stack traces and the debugger then point at `User.kt:12` (the annotation) instead of a line-less frame. Also lets the IDE map a generated call back to its annotation. |
| P2 | Write a **`manifest.json`** next to the listings: classes, generated members, constraints, source file, offsets | The IDE must not parse the free-form text listing. |
| P3 | Extract `constraint-model` | One source of truth for the compiler and the IDE. |

## 5. Features, by milestone

**M0. Spike (1-2 days, throwaway).** Answer before committing to the rest:
1. Does an IDE plugin on the current IntelliJ (2025.3 or newer) load fine against the K2 Kotlin plugin?
2. Does turning off the registry flag for non-bundled compiler plugins show our FIR-declared `$validate...`
   members in the editor? (Community sources only; untested.) If it works it is a free partial win and the plan
   documents it; it never replaces the plugin because IR content is still invisible.
3. How does a plugin find the build output reliably in Gradle multi-module projects (module -> compilation ->
   `build/generated/field-validator/<compilation>`)?

**M1. Show generated code (MVP, approach A).**
- Gutter icon on every class, constrained property and function that has generated code.
- Click, or an intention "Show generated code (field-validator)", opens a popup / tool window with the listing for
  that element and jumps to the right member.
- "Stale" banner when the source is newer than the listing, with a "Build module" button.
- Acceptance: for the sample `Settings` class the popup shows the rewritten `set(...)` with `checkRange(...)`, the
  `init`/constructor calls and `$validateBodyProperties`.

**M2. Inline summaries.** Declarative inlay hints (the API JetBrains recommends for new work) or Code Vision above a
constrained class: `field-validator: 4 checks in $validateConstructorProperties`; per property, a small
`checked: Range(18..150)` hint. Each hint is clickable and opens M1's popup at that member.

**M3. Compute from source (approach B).** Same UI, but works without a build: render from the Analysis API using
`constraint-model`. A status chip shows `in sync with last build` or `differs from last build (rebuild)`.

**M4. Live diagnostics in the editor.** Inspections that mirror the FIR errors so they show as red squiggles while
typing (wrong type, invalid regex, `min > max`, empty/ambiguous `@OneOf`, `@NotBlank` on a nullable type, constraint on a
property without a field). They reuse `ConstraintSpec.validate`, so messages match the compiler's. Also the
planned inspection for **hardcoded literal arguments that violate a constraint**, for example `User(age = 7)`.

**M5. Navigation and tooling.**
- Console hyperlinks and folding for stack-trace frames named `$validate...` that jump to the annotation (needs P1).
- Quick fix / action "Generate tests for this class" (the existing roadmap item): boundary and invalid cases per
  constraint.
- "Find usages of constraints", and a tool window that lists every constrained class in the project.

**M6. Distribution.** JetBrains Marketplace listing, signing, release workflow. The plugin version follows the same
calendar versioning as the library.

## 6. Technology

- **Build:** IntelliJ Platform Gradle Plugin 2.x (JetBrains' docs list 2.20.1 as current; confirm the exact version and
  its minimum Gradle at the start of M0), Kotlin, Gradle 9.
- **Extension points:** declarative inlay hints, line markers (gutter), intentions, local inspections, tool window,
  console filter. Kotlin PSI plus the K2 Analysis API for type and annotation resolution.
- **Tests:** IntelliJ's light fixture tests (`BasePlatformTestCase`) with Kotlin sources for M1-M4, plain unit tests for
  `constraint-model`, and a sample project fixture for the Gradle output lookup.
- **Compatibility:** the Kotlin compiler plugin is locked to one Kotlin minor, while the IDE plugin is not tied to the
  project's Kotlin at all (it only reads annotations and build output). Declare a supported IDE range and test its two
  newest releases.

## 7. Risks

| Risk | Mitigation |
|---|---|
| IDE internals and the Kotlin plugin API change between releases | Use only documented extension points, pin a tested IDE range, keep an IDE-version CI matrix |
| A (build output) goes stale | Visible stale marker; B removes the dependency on a build |
| B drifts from the compiler | Both use `constraint-model`, plus a golden-file test that renders the sample classes and compares them with the compiler's real listing |
| Marketplace publication needs a vendor account and signing keys | Needs the repo owner; treat as an external dependency of M6 |
| Large scope | Ship M0 -> M1 first, each milestone on its own branch and release |

## 8. Out of scope

Running the compiler inside the IDE, editing the generated code, supporting K1 mode, other IDEs (Android Studio
works only if it ships a compatible Kotlin plugin), and a standalone CLI viewer.

## 9. Rough effort (one developer)

M0 2 days, P1-P3 3-4 days, M1 1 week, M2 3-4 days, M3 1-2 weeks, M4 1 week, M5 1-2 weeks, M6 3-4 days.
MVP that answers "show me what the library did": **P2 + M0 + M1, about 2 weeks.**

## 10. Decisions

Answered by the repo owner:
1. **Approach: A first, then B** (read the build listing first, compute from source later).
2. **Extract `constraint-model` as a published artifact: yes** (prerequisite P3).
3. **Oldest supported IDE: 2025.3** (the first K2-only release) and newer.
4. **JetBrains Marketplace account:** still open; only needed for M6, after the first milestones.

Note on "why does kotlinx.serialization show in the editor without installing anything": the IDE's Kotlin plugin
ships its own bundled copy of the serialization compiler plugin (like Compose and Parcelize) and enables it when
the Gradle build applies `kotlin("plugin.serialization")`. It does not load the jar Gradle passes to the compiler.
Third-party plugins like ours are ignored unless the registry flag
`kotlin.k2.only.bundled.compiler.plugins.enabled` is turned off, which makes the IDE run our jar against its own
embedded Kotlin compiler (version mismatch is the risk). Even then only FIR declarations would appear: bodies and
`init` blocks are IR and stay invisible, as with serialization. M0 tests the flag; the plugin does not depend on it.

## Sources checked while scoping

- IntelliJ Platform Gradle Plugin 2.x docs: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html
- Inlay hints API (declarative provider recommended): https://plugins.jetbrains.com/docs/intellij/inlay-hints.html
- K1 mode deprecation, K2-only from 2025.3: https://blog.jetbrains.com/idea/2025/12/the-deprecation-of-k1-mode/
- Third-party compiler plugins in the K2 IDE (community discussion, unconfirmed): https://slack-chats.kotlinlang.org/t/16319098/the-registry-key-for-using-non-jetbrains-compiler-plugins-is
