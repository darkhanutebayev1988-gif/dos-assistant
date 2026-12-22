package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.crash.CrashReportFormat
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Android's ICU regex engine rejects the (?U) flag (UNICODE_CHARACTER_CLASS) with PatternSyntaxException at class
 * init, while the desktop JVM accepts it. That slipped through unit tests once and crashed the app on launch.
 * This test fails if any source uses such flags or \w \b (which behave differently on JVM vs ICU for Cyrillic).
 */
class RegexSafetyTest {
    private val roots = listOf("src/main", "../gateway/src/main", "../ipc/src/main")

    private fun sources(): List<File> = roots.map { File(it) }.filter { it.isDirectory }
        .flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "Rx.kt" }.toList() }

    @Test fun noUppercaseEmbeddedFlagsOrJvmOnlyConstructs() {
        val files = sources()
        assumeTrue("source tree not available (running on device)", files.isNotEmpty())
        val embeddedFlag = Regex("""\(\?[a-zA-Z]*[A-Z][a-zA-Z-]*[):]""")     // e.g. (?iU) (?U) (?U:...
        val bad = mutableListOf<String>()
        for (f in files) f.readLines().forEachIndexed { i, line ->
            if (embeddedFlag.containsMatchIn(line)) bad += f.name + ":" + (i + 1) + " uppercase embedded regex flag"
            if (line.contains("UNICODE_CHARACTER_CLASS") || line.contains("RegexOption.COMMENTS")) bad += f.name + ":" + (i + 1) + " JVM-only regex option"
            if (Regex("""\\\\[wWbB]""").containsMatchIn(line)) bad += f.name + ":" + (i + 1) + " \\w/\\b (use \\p{L}\\p{N} and lookarounds)"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun regexHelperIsUsedForCaseInsensitivity() {
        val files = sources()
        assumeTrue(files.isNotEmpty())
        val inline = files.filter { f -> f.readText().contains("(?i)") }.map { it.name }
        assertTrue("use rxI() instead of an inline (?i): " + inline, inline.isEmpty())
    }

    @Test fun crashReportContainsTraceAndDevice() {
        val text = CrashReportFormat.format(0L, "main", IllegalStateException("boom"), "Xiaomi Test, Android 14")
        assertTrue(text.contains("IllegalStateException: boom"))
        assertTrue(text.contains("Xiaomi Test"))
        assertTrue(text.contains("Thread: main"))
    }
}
