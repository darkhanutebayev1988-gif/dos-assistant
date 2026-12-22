package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.android.BackgroundDecision
import kz.utebayev.offlineassistant.core.android.BackgroundEligibility
import kz.utebayev.offlineassistant.core.android.ScreenNode
import kz.utebayev.offlineassistant.core.android.ScreenPaymentGuard
import kz.utebayev.offlineassistant.core.android.ScreenTapMatcher
import kz.utebayev.offlineassistant.core.android.ScreenTextSummary
import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.policy.ActionGate
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.DenyReason
import kz.utebayev.offlineassistant.core.policy.GateDecision
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.voice.WakeCommandFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V21BackgroundAgentTest {
    private val p = IntentParser()
    private val deny = BankingDenylist(listOf("kz.custom.wallet"))
    private val router = CommandRouter(p, deny)

    @Test fun parseScreenNavigationInKazakhRussianEnglish() {
        listOf("артқа қайт", "артқа", "назад", "вернись назад", "go back")
            .forEach { assertEquals(it, LocalIntent.ScreenBack, p.parse(it)) }

        listOf("басты экранға шық", "басты экран", "қолданбаны жап", "мұны жап", "жап", "домой", "на главный экран", "закрой приложение", "закрой", "go home", "close app")
            .forEach { assertEquals(it, LocalIntent.ScreenHome, p.parse(it)) }

        listOf("соңғы қолданбалар", "ашық қолданбалар", "недавние приложения", "recent apps")
            .forEach { assertEquals(it, LocalIntent.ScreenRecents, p.parse(it)) }

        listOf("төмен түсір", "төмен жылжыт", "листай вниз", "прокрути вниз", "вниз", "scroll down")
            .forEach { assertEquals(it, LocalIntent.ScreenScroll(down = true), p.parse(it)) }

        listOf("жоғары көтер", "жоғары жылжыт", "листай вверх", "прокрути вверх", "вверх", "scroll up")
            .forEach { assertEquals(it, LocalIntent.ScreenScroll(down = false), p.parse(it)) }

        listOf("экранда не жазылған", "экранда не бар", "экранды оқы", "экранды оқып бер", "экранды оқышы", "что на экране", "прочитай экран", "read screen", "what's on screen")
            .forEach { assertEquals(it, LocalIntent.ReadScreen, p.parse(it)) }
    }

    @Test fun parseScreenTapInKazakhRussianEnglish() {
        assertEquals(LocalIntent.ScreenTap("Жалғастыру"), p.parse("Жалғастыру бас"))
        assertEquals(LocalIntent.ScreenTap("Жіберу"), p.parse("Жіберу батырмасын бас"))
        assertEquals(LocalIntent.ScreenTap("Келесі"), p.parse("Келесі басып жібер"))
        assertEquals(LocalIntent.ScreenTap("Далее"), p.parse("нажми Далее"))
        assertEquals(LocalIntent.ScreenTap("Поиск"), p.parse("нажми на Поиск"))
        assertEquals(LocalIntent.ScreenTap("Настройки"), p.parse("кликни Настройки"))
        assertEquals(LocalIntent.ScreenTap("Next"), p.parse("tap Next"))
        assertEquals(LocalIntent.ScreenTap("Settings"), p.parse("click Settings"))
    }

    @Test fun negatedScreenCommandsAreRejected() {
        listOf(
            "жаппа", "қолданбаны жаппа", "мұны жаппашы", "баспа", "жалғастыру баспа",
            "төмен түсірме", "жоғары көтерме", "артқа қайтпа",
            "экранды оқыма", "экранды оқымашы", "не читай экран", "don't read screen",
            "не закрывай", "не закрывай приложение", "не нажимай", "не нажимай далее",
            "don't close", "don't close app", "don't tap", "don't tap next", "don't scroll",
        ).forEach {
            assertNull("Must reject negated command: " + it, p.parse(it))
        }
    }

    @Test fun bankingAndPaymentProtectionOnScreenActions() {
        // Banking packages blocked
        listOf("kz.kaspi.mobile", "kz.halykbank.mobile", "kz.forte.mobile", "kz.bereke.mobile", "com.google.android.apps.walletnfcrel", "kz.custom.wallet")
            .forEach { assertFalse("Bank pkg must be blocked: " + it, ScreenPaymentGuard.isPackageAllowed(it, deny)) }
        listOf("org.telegram.messenger", "com.whatsapp", "com.android.chrome", "com.android.settings")
            .forEach { assertTrue("Normal pkg allowed: " + it, ScreenPaymentGuard.isPackageAllowed(it, deny)) }

        // Payment tap labels blocked at ActionGate, CommandRouter, and ScreenPaymentGuard
        listOf("төлеу", "төле", "аудару", "аудар", "оплатить", "оплата", "перевести", "перевод", "подтвердить перевод", "купить", "pay", "transfer", "checkout", "confirm payment", "send money")
            .forEach { lbl ->
                assertTrue("Payment label blocked: " + lbl, ScreenPaymentGuard.isPaymentLabel(lbl))
                val gate = ActionGate.evaluate(LocalIntent.ScreenTap(lbl), Origin.OWNER_VOICE, deny)
                assertTrue("ActionGate must deny tap on " + lbl, gate is GateDecision.Deny)
            }

        listOf("төлеу бас", "аудару бас", "нажми оплатить", "нажми перевести", "tap pay", "tap checkout")
            .forEach { cmd ->
                val res = router.handle(Input.Owner(cmd, Origin.OWNER_VOICE))
                assertTrue("Router must block payment tap command: " + cmd, res is RouteResult.Blocked)
                assertEquals(DenyReason.MONEY_NOT_SUPPORTED, (res as RouteResult.Blocked).reason)
            }

        // Safe tap labels allowed
        assertEquals(GateDecision.Allow, ActionGate.evaluate(LocalIntent.ScreenTap("Келесі"), Origin.OWNER_VOICE, deny))
        assertEquals(GateDecision.Allow, ActionGate.evaluate(LocalIntent.ScreenTap("Поиск"), Origin.OWNER_VOICE, deny))
    }

    @Test fun passwordNodesHiddenAndPaymentNodesNeverMatched() {
        val nodes = listOf(
            ScreenNode("Жаңалықтар", null, isPassword = false, isVisible = true),
            ScreenNode("secret1234", null, isPassword = true, isVisible = true),
            ScreenNode("Hidden text", null, isPassword = false, isVisible = false),
            ScreenNode("Жаңалықтар", null, isPassword = false, isVisible = true), // duplicate
            ScreenNode(null, "Іздеу", isPassword = false, isVisible = true, isClickable = true),
            ScreenNode("Оплатить 5000 тг", null, isPassword = false, isVisible = true, isClickable = true),
            ScreenNode("Келесі", null, isPassword = false, isVisible = true, isClickable = true),
        )
        val summary = ScreenTextSummary.summarize(nodes)
        assertTrue(summary.contains("Жаңалықтар"))
        assertTrue(summary.contains("Іздеу"))
        assertFalse("Password field must NEVER be read", summary.contains("secret1234"))
        assertFalse("Invisible node must NEVER be read", summary.contains("Hidden text"))
        assertEquals("Deduplicated", 1, Regex("Жаңалықтар").findAll(summary).count())

        // Tap matcher finds safe clickable button, refuses password and payment nodes
        assertEquals(4, ScreenTapMatcher.findBestIndex(nodes, "іздеу"))
        assertEquals(6, ScreenTapMatcher.findBestIndex(nodes, "келесі"))
        assertNull(ScreenTapMatcher.findBestIndex(nodes, "secret1234"))
        assertNull(ScreenTapMatcher.findBestIndex(nodes, "Hidden text"))
        assertNull(ScreenTapMatcher.findBestIndex(nodes, "Оплатить"))
        assertNull(ScreenTapMatcher.findBestIndex(nodes, "5000")) // node text contains "Оплатить" -> blocked!
    }

    @Test fun backgroundExecutionEligibility() {
        val headless = listOf(
            "Telegram аш",
            "оятқыш 7:30",
            "еске сал 10 минуттан кейін су іш",
            "ватсапқа кім жазды",
            "ватсаптан сообщение оқыма",
            "соңғы қоңыраулар",
            "артқа қайт",
            "басты экранға шық",
            "соңғы қолданбалар",
            "төмен түсір",
            "экранды оқы",
            "Келесі бас",
        )
        for (cmd in headless) {
            val res = router.handle(Input.Owner(cmd, Origin.OWNER_VOICE))
            assertEquals("Should run headless: " + cmd, BackgroundDecision.RUN_HEADLESS, BackgroundEligibility.decide(res))
        }

        // Blocked commands speak refusal in background without opening MainActivity
        for (cmd in listOf("Kaspi аш", "төлеу бас", "ақша аудар 5000")) {
            val res = router.handle(Input.Owner(cmd, Origin.OWNER_VOICE))
            assertEquals("Should speak blocked: " + cmd, BackgroundDecision.SPEAK_BLOCKED, BackgroundEligibility.decide(res))
        }

        // Sensitive / UI / Biometric commands MUST open MainActivity
        val needsUi = listOf(
            "смс +77011234567 Сәлем",
            "қоңырау шал +77011234567",
            "қайта шал",
            "ватсаптан Берекеге қоңырау шал",
            "Айгүлге жауап бер: жақсы",
            "сұра: бас ауруы деген не",
            "тексер: коды айтыңыз",
            "көмек",
        )
        for (cmd in needsUi) {
            val res = router.handle(Input.Owner(cmd, Origin.OWNER_VOICE))
            assertEquals("Must open UI/biometric: " + cmd, BackgroundDecision.OPEN_UI, BackgroundEligibility.decide(res))
        }
    }

    @Test fun screenCommandsAreActionableAfterWakeWord() {
        val dos = AssistantNames.wakeWordsFor("Дос")
        val parse: (String) -> Any? = { p.parse(it) }
        assertTrue(WakeCommandFilter.isActionable("Ей, Дос, экранды оқы", dos, parse))
        assertTrue(WakeCommandFilter.isActionable("Ей, Дос, артқа қайт", dos, parse))
        assertTrue(WakeCommandFilter.isActionable("Ей, Дос, төмен түсір", dos, parse))
        assertTrue(WakeCommandFilter.isActionable("Ей, Дос, Келесі бас", dos, parse))
        assertFalse(WakeCommandFilter.isActionable("Ей, Дос, экранды оқыма", dos, parse))
    }
}
