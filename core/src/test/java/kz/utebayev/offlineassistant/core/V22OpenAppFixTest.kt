package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.android.AppMatcher
import kz.utebayev.offlineassistant.core.android.BackgroundDecision
import kz.utebayev.offlineassistant.core.android.BackgroundEligibility
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V22OpenAppFixTest {
    private val p = IntentParser()
    private fun open(s: String) = p.parse(s) as? LocalIntent.OpenApp

    @Test fun kazakhOpenPhrasesParseToOpenApp() {
        val phrases = listOf(
            "ватсапты аш", "ватсапта аш", "ватсапты ашшы", "ватсапта ашшы", "ватсап аш", "ватсап-та ашшы", "WhatsApp-та ашшы",
            "ватсапты ашып бер", "ватсапты ашып берші", "ватсапты ашып жібер", "ватсапты ашып жіберші",
            "ватсапты аша сал", "ватсапты аша салшы", "ватсапты ашсаңшы",
            "ватсапқа кір", "ватсапқа кірші", "ватсапқа кіріп бер",
            "открой ватсап", "зайди в ватсап", "ватсап открой",
            "телеграмды аш", "ютубты аш", "инстаграмды аш", "тиктокты аш", "баптауларды аш", "камераны аш",
            "дос ватсапты ашшы", "Дос, ватсапта ашшы", "Ей, Дос, ватсапты ашшы", "ей дос ватсапта ашшы",
        )
        for (s in phrases) assertTrue("not OpenApp: " + s + " -> " + p.parse(s), open(s) != null)
    }

    @Test fun openNegationsStayNull() {
        for (s in listOf("ватсапты ашпа", "ватсапқа кірме", "не открывай ватсап", "ватсапты ашпашы", "не заходи в ватсап"))
            assertNull("negation ran: " + s + " -> " + p.parse(s), p.parse(s))
    }

    private val apps = listOf(
        AppMatcher.App("com.whatsapp", "WhatsApp"),
        AppMatcher.App("org.telegram.messenger", "Telegram"),
        AppMatcher.App("com.google.android.youtube", "YouTube"),
        AppMatcher.App("com.instagram.android", "Instagram"),
        AppMatcher.App("com.zhiliaoapp.musically", "TikTok"),
        AppMatcher.App("com.android.settings", "Баптаулар"),
        AppMatcher.App("com.android.camera", "Камера"),
        AppMatcher.App("com.miui.gallery", "Галерея"),
        AppMatcher.App("com.google.android.calculator", "Калькулятор"),
        AppMatcher.App("com.spotify.music", "Spotify"),
        AppMatcher.App("kz.kaspi.mobile", "Kaspi.kz"),
        AppMatcher.App("kz.halyk.onlinebank", "Halyk Homebank"),
    )

    private fun pkg(q: String) = AppMatcher.match(open(q)?.query ?: q, apps)?.pkg

    @Test fun matcherResolvesCyrillicAndSuffixes() {
        val expect = mapOf(
            "ватсапты" to "com.whatsapp", "ватсапта" to "com.whatsapp", "ватсапқа" to "com.whatsapp", "уатсап" to "com.whatsapp",
            "вацап" to "com.whatsapp", "ватсап-та" to "com.whatsapp", "WhatsApp-та" to "com.whatsapp",
            "телеграмды" to "org.telegram.messenger", "ютубты" to "com.google.android.youtube",
            "инстаграмды" to "com.instagram.android", "тиктокты" to "com.zhiliaoapp.musically",
            "баптауларды" to "com.android.settings", "настройки" to "com.android.settings",
            "камераны" to "com.android.camera", "галереяны" to "com.miui.gallery", "калькуляторды" to "com.google.android.calculator",
        )
        for ((q, e) in expect) assertEquals("query " + q, e, pkg(q))
        // end-to-end from the spoken sentence
        for (s in listOf("ватсапта ашшы", "ватсапты ашып берші", "ватсапқа кірші", "Ей, Дос, ватсапты ашшы"))
            assertEquals(s, "com.whatsapp", pkg(s))
    }

    @Test fun transliterationFallback() {
        assertEquals("com.spotify.music", AppMatcher.match("спотифай", apps)?.pkg)
        assertEquals("com.spotify.music", AppMatcher.match("спотифайды аш".substringBefore(" аш"), apps)?.pkg)
        assertEquals("spotifay", AppMatcher.toLatin("спотифай"))
    }

    @Test fun bankingStillBlocked() {
        val dl = BankingDenylist()
        val router = CommandRouter(p, dl)
        for (s in listOf("каспиді аш", "халық банкті аш", "каспи аш", "открой каспи")) {
            val r = router.handle(Input.Owner(s, Origin.OWNER_VOICE))
            assertEquals("banking not blocked: " + s + " -> " + r, BackgroundDecision.SPEAK_BLOCKED, BackgroundEligibility.decide(r))
        }
        // even if a bank were resolved by the matcher, the executor checks the resolved package
        assertTrue(dl.isDenied("kz.kaspi.mobile", "Kaspi.kz"))
        assertTrue(dl.matchesQuery("каспиді"))
    }

    @Test fun eligibilityHeadlessForOpenApp() {
        val router = CommandRouter(p, BankingDenylist())
        for (s in listOf("ватсапта ашшы", "ватсапты ашшы", "ватсапты ашып берші", "ватсапқа кірші", "дос ватсапты ашшы", "телеграмды аш", "ютубты аш")) {
            val r = router.handle(Input.Owner(s, Origin.OWNER_VOICE))
            assertEquals(s + " -> " + r, BackgroundDecision.RUN_HEADLESS, BackgroundEligibility.decide(r))
        }
    }
}
