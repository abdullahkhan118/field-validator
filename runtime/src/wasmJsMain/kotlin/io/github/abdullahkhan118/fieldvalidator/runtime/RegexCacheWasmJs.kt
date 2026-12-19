package io.github.abdullahkhan118.fieldvalidator.runtime

private val compiledPatterns = HashMap<String, Regex>()

internal actual fun cachedRegex(key: String, create: () -> Regex): Regex = compiledPatterns.getOrPut(key, create)
