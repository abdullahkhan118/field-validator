package io.github.abdullahkhan118.fieldvalidator.runtime

import java.util.concurrent.ConcurrentHashMap

private val compiledPatterns = ConcurrentHashMap<String, Regex>()

internal actual fun cachedRegex(key: String, create: () -> Regex): Regex = compiledPatterns.getOrPut(key, create)
