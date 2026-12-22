package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.android.BackgroundDecision
import kz.utebayev.offlineassistant.core.android.BackgroundEligibility
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.voice.FollowUpCancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V23CloseAndWaMsgTest {
    private val p = IntentParser()
    private val router = CommandRouter(p, BankingDenylist())
    private fun route(s: String) = router.handle(Input.Owner(s, Origin.OWNER_VOICE))
    private fun wa(s: String) = p.parse(s) as? LocalIntent.WhatsAppMessage

    @Test fun closeNamedAppGoesHomeHeadless() {
        for (s in listOf("осы ватсапты жап", "ватсапты жап", "WhatsApp-ты жап", "инстаграмды жап", "инстаграмды жапшы", "инстаграмды жауып таста",
            "ватсапты жауып таста", "ватсапты жаба салшы", "закрой ватсап", "закрой инстаграм", "close whatsapp", "close instagram", "дос ватсапты жап")) {
            assertEquals(s + " -> " + p.parse(s), LocalIntent.ScreenHome, p.parse(s))
            assertEquals(s, BackgroundDecision.RUN_HEADLESS, BackgroundEligibility.decide(route(s)))
        }
    }

    @Test fun closeNegationsAreNull() {
        for (s in listOf("ватсапты жаппа", "инстаграмды жаппа", "не закрывай ватсап", "don't close instagram", "осы ватсапты жаппа"))
            assertNull(s + " -> " + p.parse(s), p.parse(s))
    }

    @Test fun waMessageWithoutText() {
        for (s in listOf("ватсаптан берекеге хабарлама жаз", "ватсаптан берекеге хабарлама жазшы", "ватсаптан берекеге жаз", "ватсапта берекеге хабарлама жібер",
            "напиши в ватсап береке", "напиши береке в ватсап", "отправь сообщение береке в ватсап", "whatsapp message bereke")) {
            val m = wa(s)
            assertTrue(s + " -> " + p.parse(s), m != null)
            assertTrue(s + " contact=" + m!!.contact, m.contact == "береке" || m.contact == "bereke")
            assertNull(s + " text=" + m.text, m.text)
        }
        assertEquals("береке", wa("ватсаптан береке-ге хабарлама жаз")?.contact)
    }

    @Test fun waMessageWithText() {
        val cases = mapOf(
            "ватсаптан берекеге мен келе жатырмын деп жаз" to "мен келе жатырмын",
            "ватсаптан берекеге сәлем деп хабарлама жібер" to "сәлем",
            "ватсаптан берекеге: сәлем" to "сәлем",
            "напиши в ватсап береке: привет" to "привет",
            "напиши береке в ватсап привет" to "привет",
        )
        for ((s, t) in cases) {
            val m = wa(s)
            assertTrue(s + " -> " + p.parse(s), m != null)
            assertEquals(s, "береке", m!!.contact)
            assertEquals(s, t, m.text)
        }
    }

    @Test fun waMessageNegationsAndNonRegression() {
        assertNull(p.parse("ватсаптан берекеге хабарлама жазба"))
        assertNull(p.parse("не пиши береке в ватсап"))
        assertTrue(p.parse("ватсаптан берекеге звандашы") is LocalIntent.WhatsAppCall)
        assertTrue(p.parse("ватсапты аш") is LocalIntent.OpenApp)
        assertTrue(p.parse("WhatsApp-ты аш") is LocalIntent.OpenApp)
        assertTrue(p.parse("Instagram-ды аш") is LocalIntent.OpenApp)
        assertTrue(p.parse("берекеге жауап бер сәлем") is LocalIntent.ReplyMessage)
        assertEquals(LocalIntent.ListMessages, p.parse("кім жазды"))
    }

    @Test fun cancelWords() {
        for (s in listOf("тоқта", "керек емес", "болды", "жоқ", "отмена", "стоп", "не надо", "cancel", "stop", "Жоқ."))
            assertTrue(s, FollowUpCancel.isCancel(s))
        for (s in listOf("сәлем мен келе жатырмын", "мен бүгін келмеймін жоқ деме", "привет как дела"))
            assertFalse(s, FollowUpCancel.isCancel(s))
    }

    @Test fun waMessageNeedsBiometricAndUi() {
        for (s in listOf("ватсаптан берекеге хабарлама жаз", "ватсаптан берекеге сәлем деп хабарлама жібер")) {
            val r = route(s)
            assertTrue(s + " -> " + r, r is RouteResult.Execute && r.needsBiometric)
            assertEquals(BackgroundDecision.OPEN_UI, BackgroundEligibility.decide(r))
        }
        assertFalse(BackgroundEligibility.isHeadlessIntent(LocalIntent.WhatsAppMessage("береке")))
    }
}
