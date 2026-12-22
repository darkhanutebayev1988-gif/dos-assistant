package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.contacts.ContactMatcher
import kz.utebayev.offlineassistant.core.llm.LlmDecision
import kz.utebayev.offlineassistant.core.llm.LlmIntentValidator
import kz.utebayev.offlineassistant.core.policy.ActionGate
import kz.utebayev.offlineassistant.core.policy.GateDecision
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage3FixesTest {
    private val p = IntentParser()
    private fun j(intent: String, slots: String = "", conf: String = "high", alts: String = "") =
        "{\"intent\":\"" + intent + "\",\"slots\":{" + slots + "},\"confidence\":\"" + conf + "\",\"alternatives\":[" + alts + "]}"

    // ---- A: WhatsApp call ----
    @Test fun whatsAppCallPhrasesFromTheOwner() {
        assertEquals(LocalIntent.WhatsAppCall("береке журегымнің қуанышы", false), p.parse("ватсаптан Береке журегымнің қуанышы деген контактіге звандашы"))
        assertEquals(LocalIntent.WhatsAppCall("aigul", false), p.parse("whatsapp call Aigul"))
        assertEquals(LocalIntent.WhatsAppCall("асқару", false), p.parse("позвони в ватсап Асқару"))
        assertEquals(LocalIntent.WhatsAppCall("нұрлан", true), p.parse("ватсап видеозвонок Нұрлан"))
        assertEquals(LocalIntent.WhatsAppCall("нұрлан", true), p.parse("WhatsApp video call Нұрлан"))
        assertEquals(LocalIntent.WhatsAppCall("айгүлге", false), p.parse("Айгүлге ватсаптан звонда"))
        assertEquals(LocalIntent.WhatsAppCall("айгүлге", false), p.parse("ватсаптан Айгүлге қоңырау шал"))
    }

    @Test fun whatsAppCallDoesNotStealOtherCommands() {
        assertTrue(p.parse("ватсаптан кім звондады") !is LocalIntent.WhatsAppCall)
        assertEquals(LocalIntent.ListMessages, p.parse("ватсапта кім жазды"))
        assertEquals(LocalIntent.Call("87015550000"), p.parse("87015550000 қоңырау шал"))
        assertNull(p.parse("ватсаптан звонда")) // no name: not understood by rules
    }

    @Test fun whatsAppCallNeedsTheSameFingerprintAsACall() {
        val i = LocalIntent.WhatsAppCall("айгүл", false)
        assertEquals(GateDecision.RequireBiometric, ActionGate.evaluate(i, Origin.OWNER_TYPED, BankingDenylist()))
        assertEquals(GateDecision.Allow, ActionGate.evaluate(LocalIntent.CapabilityQuestion("alarm"), Origin.OWNER_TYPED, BankingDenylist()))
    }

    private val contacts = listOf(1L to "Береке жүрегімнің қуанышы", 2L to "Айгүл Нұрланқызы", 3L to "Асқар Бекзат", 4L to "Асқар Нұрлан", 5L to "Дима")
    private fun ids(q: String) = ContactMatcher.match(q, contacts).map { it.id }

    @Test fun contactMatchingIgnoresCaseEndingsScriptAndVowelConfusion() {
        assertEquals(listOf(1L), ids("береке журегымнің қуанышы"))
        assertEquals(listOf(1L), ids("Береке жүрегімнің қуанышы деген контактіге"))
        assertEquals(listOf(1L), ids("bereke juregimnin kuanyshy"))
        assertEquals(listOf(2L), ids("Aigul"))
        assertEquals(listOf(2L), ids("Айгүлге"))
        assertEquals(listOf(5L), ids("Диме"))
        assertEquals(setOf(3L, 4L), ids("Асқар").toSet())
        assertEquals(listOf(4L), ids("Асқар Нұрлан"))
        assertEquals(emptyList<Long>(), ids("Сәуле"))
        assertEquals(ContactMatcher.norm("Айгүл"), ContactMatcher.norm("aigul"))
        assertEquals(ContactMatcher.norm("жүрегімнің"), ContactMatcher.norm("журегымнін"))
    }

    @Test fun modelContactMustBeInTheSentence() {
        val ok = LlmIntentValidator.validate(j("whatsapp_call", "\"contact\":\"Айгүл\""), "ватсаптан Айгүлге звандашы")
        assertEquals(LocalIntent.WhatsAppCall("Айгүл", false), (ok as LlmDecision.Act).option.intent)
        val invented = LlmIntentValidator.validate(j("whatsapp_call", "\"contact\":\"Нұрлан\""), "ватсаптан Айгүлге звандашы")
        assertTrue(invented is LlmDecision.Fallback)
        val video = LlmIntentValidator.validate(j("whatsapp_video_call", "\"contact\":\"Askar\""), "whatsapp video call Askar")
        assertEquals(LocalIntent.WhatsAppCall("Askar", true), (video as LlmDecision.Act).option.intent)
    }

    // ---- B: capability questions ----
    @Test fun capabilityQuestionsAreAnsweredNeverExecuted() {
        assertEquals(LocalIntent.CapabilityQuestion("wa_call"), p.parse("сен ватсаптан звандай аласың ба?"))
        assertEquals(LocalIntent.CapabilityQuestion("alarm"), p.parse("can you set an alarm?"))
        assertEquals(LocalIntent.CapabilityQuestion("call"), p.parse("можешь ли ты позвонить маме"))
        assertEquals(LocalIntent.CapabilityQuestion("money"), p.parse("ақша аудара аласың ба"))
        assertEquals(LocalIntent.CapabilityQuestion("other"), p.parse("сен құлаққа ән айта аласың ба"))
        assertEquals(LocalIntent.Help, p.parse("не істей аласың"))
        // an explicit check request still works
        assertEquals(LocalIntent.CheckScam("кодты айтыңыз"), p.parse("тексер: кодты айтыңыз"))
    }

    @Test fun modelCannotPickScamCheckForACasualSentence() {
        val d = LlmIntentValidator.validate(j("check_scam", "\"text\":\"x\""), "сен ватсаптан звандай аласың ба")
        assertTrue("got " + d, d is LlmDecision.Fallback)
        val explicit = LlmIntentValidator.validate(j("check_scam"), "бұл хабар алаяқтық па: картаңыз бұғатталды")
        assertTrue(explicit is LlmDecision.Act)
    }

    // ---- C: learning ----
    @Test fun rejectionAlternativesAndLearnability() {
        val d = LlmIntentValidator.validate(j("list_messages", alts = "\"announce_on\""), "хабар бар ма")
        val act = d as LlmDecision.Act
        assertEquals(listOf("announce_on", "ask_online"), act.alternatives.map { it.name })
        // read-only/help/scam answers are never stored as learned phrases; real actions are
        assertNull(LlmIntentValidator.encode(LocalIntent.Help))
        assertNull(LlmIntentValidator.encode(LocalIntent.CheckScam("x")))
        assertNull(LlmIntentValidator.encode(LocalIntent.CapabilityQuestion("alarm")))
        val wa = LocalIntent.WhatsAppCall("Айгүл", true)
        val back = LlmIntentValidator.validate(LlmIntentValidator.encode(wa)!!, "ватсаптан Айгүлге видеоқоңырау шал")
        assertEquals(wa, (back as LlmDecision.Act).option.intent)
    }

    // ---- D: regressions from the phone ----
    @Test fun capabilityOnlineIsNotACloudOffer() {
        assertEquals(LocalIntent.CapabilityQuestion("online"), p.parse("интернетке шыға аласың ба?"))
    }

    @Test fun alarmInKazakhWordsAndRussianOpenVerb() {
        assertEquals(LocalIntent.SetAlarm(7, 0, null), p.parse("таңертең жетіде оятшы"))
        assertEquals(LocalIntent.SetAlarm(20, 0, null), p.parse("кешке сегізде оят"))
        assertEquals(LocalIntent.SetAlarm(7, 30, null), p.parse("жеті жарымда оятшы"))
        assertEquals(LocalIntent.SetAlarm(6, 0, null), p.parse("мені таңертең алтыда оят"))
        assertEquals(LocalIntent.OpenApp("калькулятор"), p.parse("калькулятор открой"))
        assertEquals(LocalIntent.OpenApp("Telegram"), p.parse("Telegram open"))
    }
}
