package kz.utebayev.offlineassistant.core.util

/**
 * Regex helpers that are safe on BOTH the JVM (unit tests) and Android's ICU engine.
 * NEVER use embedded flags other than none: ICU rejects (?U) (UNICODE_CHARACTER_CLASS) with PatternSyntaxException.
 * Kotlin's IGNORE_CASE is Unicode-aware on the JVM (it adds UNICODE_CASE) and ICU is Unicode-aware by default.
 * Do not use \w or \b for Cyrillic/Kazakh text: use [\p{L}\p{N}_] and (?<!\p{L}) / (?!\p{L}) instead.
 */
fun rxI(pattern: String): Regex = Regex(pattern, RegexOption.IGNORE_CASE)
