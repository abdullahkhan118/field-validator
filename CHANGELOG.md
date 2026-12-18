# Changelog

## 0.1.0 (2026-12-18, not yet published)

First release.

- Constraint annotations `@Range` (Int, Long, Double, Float, Short, Byte), `@Pattern`, `@Distinct` (String and numeric).
- Kotlin compiler plugin (Kotlin 2.5.x, JVM) inserting the checks into the constructor path: private
  properties, plain parameters, `copy()`, secondary constructors, nested/inner/generic/local classes,
  value classes, kotlinx.serialization decoding (both plugin orders).
- FIR compile errors at the annotation: wrong type, invalid regex, `min > max`, empty `@Distinct`,
  constraint on an unsupported declaration.
- Gradle plugin `io.github.abdullahkhan118.fieldvalidator` that adds the runtime artifacts and
  refuses to apply on a mismatching Kotlin version.
- Published to GitHub Packages (and as GitHub Release assets) by a tag-triggered workflow.
- Replaced the earlier KSP processor; the processor and KotlinPoet are gone.
