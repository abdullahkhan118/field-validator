# Changelog

Releases are versioned automatically with calendar versioning (`YYYY.MM.MICRO`) and each GitHub Release
carries generated notes: see the [Releases page](https://github.com/abdullahkhan118/field-validator/releases).

## Initial feature set (first release)

- Constraint annotations `@Range` (Int, Long, Double, Float, Short, Byte), `@Pattern`, `@Distinct` (String and numeric).
- Kotlin compiler plugin (Kotlin 2.5.x, JVM) inserting the checks into the constructor path: private
  properties, plain parameters, `copy()`, secondary constructors, nested/inner/generic/local classes,
  value classes, kotlinx.serialization decoding (both plugin orders).
- FIR compile errors at the annotation: wrong type, invalid regex, `min > max`, empty `@Distinct`,
  constraint on an unsupported declaration.
- Gradle plugin `io.github.abdullahkhan118.fieldvalidator` that adds the runtime artifacts and
  refuses to apply on a mismatching Kotlin version.
- Jakarta-style constraint set (numbers, text, size, boolean, e-mail, date/time) with one flat annotation package.
- Constraints on function and secondary-constructor parameters (checked on entry) and on `var` setters.
- Published to GitHub Packages and as GitHub Release assets.
- Replaced the earlier KSP processor; the processor and KotlinPoet are gone.
