package kz.utebayev.offlineassistant.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v20 regression guard for the v19 crash "No ActivityResultRegistryOwner was provided via LocalActivityResultRegistryOwner".
 * Android framework classes are stubs in JVM unit tests, so this checks the source rules instead:
 * every Compose LocalContext override must use AppLang.wrapUi (a ContextWrapper around the Activity), never a
 * createConfigurationContext() result; and AppLang.wrapUi / findActivity keep the Activity in the wrapper chain.
 */
class V20LocaleCrashTest {
    private fun src(rel: String): String {
        val candidates = listOf("src/main/java/kz/utebayev/offlineassistant/core/", "core/src/main/java/kz/utebayev/offlineassistant/core/")
        val f = candidates.map { File(it + rel) }.firstOrNull { it.isFile } ?: error("missing " + rel + " in " + File(".").absolutePath)
        return f.readText()
    }

    @Test fun composeLocalContextOverridesKeepTheActivity() {
        val screens = src("ui/Screens.kt")
        val provides = Regex("LocalContext\\s+provides\\s+([A-Za-z_][A-Za-z0-9_.]*)").findAll(screens).map { it.groupValues[1] }.toList()
        assertTrue("expected LocalContext overrides in Screens.kt", provides.isNotEmpty())
        provides.forEach { assertTrue("LocalContext provides " + it + " must be a wrapUi context", it == "lc") }
        assertFalse("no langContext() (createConfigurationContext) may feed LocalContext",
            Regex("val lc = remember\\([^)]*\\) \\{ vm\\.langContext").containsMatchIn(screens))
        assertTrue(screens.contains("AppLang.wrapUi(base, lang)"))
        assertTrue("AppLanguage must also provide the registry owner explicitly", screens.contains("LocalActivityResultRegistryOwner provides owner"))
    }

    @Test fun wrapUiIsAContextWrapperAroundTheBase() {
        val app = src("android/AppLang.kt")
        assertTrue(app.contains("class UiContext(base: Context, private val localized: Context) : ContextWrapper(base)"))
        assertTrue(app.contains("fun wrapUi(base: Context, lang: String): Context = UiContext(base, context(base, lang))"))
        assertTrue(app.contains("override fun getResources(): Resources = localized.resources"))
        assertTrue("findActivity must follow ContextWrapper links", app.contains("(c as? ContextWrapper)?.baseContext"))
    }

    @Test fun noDirectActivityCastsOfLocalContext() {
        val dir = listOf(File("src/main/java"), File("core/src/main/java")).first { it.isDirectory }
        val bad = dir.walkTopDown().filter { it.extension == "kt" }.filter {
            Regex("LocalContext\\.current\\s+as\\??\\s+(Fragment|Component)?Activity").containsMatchIn(it.readText())
        }.toList()
        assertTrue("direct casts: " + bad, bad.isEmpty())
    }

    /** Model of Compose's owner lookup: it walks ContextWrapper links only; a configuration context is a dead end. */
    private class Node(val isWrapper: Boolean, val isOwner: Boolean, val base: Node?)
    private fun findsOwner(start: Node): Boolean {
        var c: Node? = start
        while (c != null) {
            if (c.isOwner) return true
            c = if (c.isWrapper) c.base else null
        }
        return false
    }

    @Test fun wrapperChainReachesOwnerButConfigurationContextDoesNot() {
        val activity = Node(isWrapper = true, isOwner = true, base = null)
        val v19 = Node(isWrapper = false, isOwner = false, base = null) // createConfigurationContext -> crash
        val v20 = Node(isWrapper = true, isOwner = false, base = activity) // UiContext(activity)
        val nested = Node(isWrapper = true, isOwner = false, base = v20) // InLang inside AppLanguage
        assertFalse(findsOwner(v19))
        assertTrue(findsOwner(v20))
        assertTrue(findsOwner(nested))
    }
}
