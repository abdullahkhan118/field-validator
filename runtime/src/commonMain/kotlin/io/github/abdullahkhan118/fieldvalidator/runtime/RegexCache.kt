package io.github.abdullahkhan118.fieldvalidator.runtime

/** Compiled `@Pattern` regexes, one per pattern (thread-safe on the JVM). */
internal expect fun cachedRegex(key: String, create: () -> Regex): Regex
