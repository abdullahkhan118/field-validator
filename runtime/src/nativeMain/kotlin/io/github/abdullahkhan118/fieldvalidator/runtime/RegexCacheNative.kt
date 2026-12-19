package io.github.abdullahkhan118.fieldvalidator.runtime

// Native code can run on several threads and a plain map is not safe there: compile the pattern each time.
internal actual fun cachedRegex(key: String, create: () -> Regex): Regex = create()
