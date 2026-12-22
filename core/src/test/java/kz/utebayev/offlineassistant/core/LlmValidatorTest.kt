package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.llm.LearnedPhrases
import kz.utebayev.offlineassistant.core.llm.LlmDecision
import kz.utebayev.offlineassistant.core.llm.LlmIntentValidator
import kz.utebayev.offlineassistant.core.llm.LlmJson
import kz.utebayev.offlineassistant.core.policy.ActionGate
import kz.utebayev.offlineassistant.core.policy.DenyReason
import kz.utebayev.offlineassistant.core.policy.GateDecision
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmValidatorTest {
    private fun j(intent: String, slots: String = "", conf: String = "high", alts: String = "") =
        "{\"intent\":\"" + intent + "\",\"slots\":{" + slots + "},\"confidence\":\"" + conf + "\",\"alternatives\":[" + alts + "]}"
    private fun act(raw: String, orig: String): LocalIntent {
        val d = LlmIntentValidator.validate(raw, orig)
        assertTrue("expected Act, got " + d, d is LlmDecision.Act)
        return (d as LlmDecision.Act).option.intent
    }
    private fun fallback(raw: String, orig: String = "бірдеңе"): String {
        val d = LlmIntentValidator.validate(raw, orig)
        assertTrue("expected Fallback, got " + d, d is LlmDecision.Fallback)
        return (d as LlmDecision.Fallback).reason
    }

    @Test fun realModelOutputsMapToAllowlist() {
        assertEquals(LocalIntent.ListMessages, act(j("list_messages"), "маған кім жазып жатыр ватсаптан"))
        assertEquals(LocalIntent.SetAnnounce(false), act(j("announce_off"), "сообщения вслух больше не читай"))
        assertEquals(LocalIntent.ListCalls, act(j("list_calls"), "кім телефон шалды маған бүгін"))
        assertEquals(LocalIntent.OpenApp("Telegram"), act(j("open_app", "\"app\":\"Telegram\""), "телеграмды аш"))
        assertEquals(LocalIntent.SetAlarm(7, 0, null), act(j("set_alarm", "\"hour\":7,\"minute\":0"), "таңертең жетіде оятшы"))
        assertEquals(LocalIntent.SetAlarm(7, 0, null), act(j("set_alarm", "\"hour\":7"), "жетіде оят"))
        assertEquals(LocalIntent.Reminder(10, "пешті өшіру"), act(j("reminder", "\"minutes\":10,\"text\":\"пешті өшіру\""), "он минуттан кейін пешті өшіруді еске сал"))
        assertEquals(LocalIntent.ReplyMessage("Айгүл", "кешігемін"), act(j("reply_message", "\"contact\":\"Айгүл\",\"text\":\"кешігемін\""), "Айгүлге жаз кешігемін"))
        assertEquals(LocalIntent.Help, act(j("help"), "не істей аласың"))
    }

    @Test fun invalidOrUnknownOutputFallsBackToOnlineOffer() {
        assertEquals("invalid_json", fallback(""))
        assertEquals("invalid_json", fallback("not json"))
        assertEquals("invalid_json", fallback("{\"intent\":\"list_messages\""))
        assertEquals("invalid_json", fallback(j("list_messages") + "x"))
        assertEquals("unknown_intent", fallback(j("delete_all_files")))
        assertEquals("unknown_intent", fallback(j("run_code")))
        assertEquals("invalid_slots", fallback(j("open_app", "\"cmd\":\"rm -rf\"")))
        assertEquals("unknown", fallback(j("unknown")))
        assertEquals("invalid_slots", fallback(j("set_alarm", "\"hour\":25,\"minute\":0")))
        assertEquals("invalid_slots", fallback(j("set_alarm", "\"hour\":7,\"minute\":60")))
        assertEquals("invalid_slots", fallback(j("reminder", "\"minutes\":0")))
        assertEquals("invalid_slots", fallback(j("reminder", "\"minutes\":999999")))
        assertEquals("invalid_slots", fallback(j("open_app")))
        assertEquals("invalid_slots", fallback(j("reply_message", "\"contact\":\"Ерлан\"")))
        assertEquals("invalid_json", fallback("{\"intent\":\"help\",\"intent\":\"call\",\"slots\":{},\"confidence\":\"high\",\"alternatives\":[]}"))
        assertEquals("invalid_json", fallback(j("help", conf = "maybe")))
    }

    @Test fun modelCannotInventPhoneNumbers() {
        assertEquals("invalid_slots", fallback(j("call", "\"number\":\"077777777777777\""), "кім телефон шалды маған бүгін"))
        assertEquals(LocalIntent.Call("87015550000"), act(j("call", "\"number\":\"87015550000\""), "8 701 555 00 00 ге қоңырау шал"))
        assertEquals("invalid_slots", fallback(j("send_sms", "\"number\":\"87010000000\",\"text\":\"сәлем\""), "смс жібер сәлем"))
    }

    @Test fun moneyIsAlwaysRefusedWhateverTheModelSays() {
        val d = LlmIntentValidator.validate(j("ask_online"), "маған 10000 теңге аударшы")
        val i = (d as LlmDecision.Act).option.intent
        assertTrue(i is LocalIntent.MoneyRequest)
        assertEquals(GateDecision.Deny(DenyReason.MONEY_NOT_SUPPORTED), ActionGate.evaluate(i, Origin.OWNER_TYPED, BankingDenylist()))
    }

    @Test fun onlineQuestionUsesOwnersOriginalSentence() {
        val i = act(j("ask_online", "\"text\":\"something else entirely\""), "как лечить мигрень у ребенка")
        assertEquals(LocalIntent.AskCloud("как лечить мигрень у ребенка"), i)
        val s = act(j("check_scam", "\"text\":\"invented\""), "алаяқтық па: кодты айтыңыз")
        assertEquals(LocalIntent.CheckScam("алаяқтық па: кодты айтыңыз"), s)
    }

    @Test fun lowConfidenceGivesChoiceButtons() {
        val d = LlmIntentValidator.validate(j("list_messages", conf = "low", alts = "\"announce_on\",\"ask_online\""), "хабар")
        assertTrue(d is LlmDecision.Choose)
        val opts = (d as LlmDecision.Choose).options.map { it.intent }
        assertEquals(listOf(LocalIntent.ListMessages, LocalIntent.SetAnnounce(true), LocalIntent.AskCloud("хабар")), opts)
        // Unknown but with slot-free alternatives -> buttons; alternatives needing slots are dropped.
        val u = LlmIntentValidator.validate(j("unknown", conf = "low", alts = "\"call\",\"list_calls\""), "қоңырау")
        assertEquals(listOf(LocalIntent.ListCalls), (u as LlmDecision.Choose).options.map { it.intent })
    }

    @Test fun llmProposalsStillNeedBiometricsForSensitiveActions() {
        val deny = BankingDenylist()
        val reply = act(j("reply_message", "\"text\":\"келемін\""), "жауап жаз келемін")
        assertEquals(GateDecision.RequireBiometric, ActionGate.evaluate(reply, Origin.OWNER_CONFIRMED, deny))
        val call = act(j("call_back"), "соған қайта хабарлас")
        assertEquals(GateDecision.RequireBiometric, ActionGate.evaluate(call, Origin.OWNER_CONFIRMED, deny))
        val bank = act(j("open_app", "\"app\":\"Kaspi.kz\""), "каспиді аш")
        assertEquals(GateDecision.Deny(DenyReason.BANKING_APP), ActionGate.evaluate(bank, Origin.OWNER_CONFIRMED, deny))
        assertEquals(GateDecision.Deny(DenyReason.NOT_FROM_OWNER), ActionGate.evaluate(LocalIntent.ListMessages, Origin.LOCAL_MODEL_PROPOSAL, deny))
    }

    @Test fun encodeRoundTripsAndLearnedPhrasesWork() {
        val intents = listOf(LocalIntent.ListMessages, LocalIntent.SetAnnounce(true), LocalIntent.SetAlarm(6, 30, null),
            LocalIntent.Reminder(5, "шай \"ыстық\""), LocalIntent.OpenApp("YouTube"), LocalIntent.ReplyMessage(null, "жолдамын"))
        for (i in intents) assertEquals(i, act(LlmIntentValidator.encode(i)!!, "x"))
        assertNull(LlmIntentValidator.encode(LocalIntent.AskCloud("q")))
        assertNull(LlmIntentValidator.encode(LocalIntent.MoneyRequest("q")))

        var saved: Map<String, String> = emptyMap()
        val lp = LearnedPhrases({ saved }, { saved = HashMap(it) })
        assertNull(lp.lookup("Ватсапта не бар?"))
        assertTrue(lp.learn("Ватсапта не бар?", LlmIntentValidator.encode(LocalIntent.ListMessages)!!))
        assertEquals(1, saved.size)
        // Same phrase with different case/punctuation hits the same entry; it is re-validated like model output.
        val hit = lp.lookup("ватсапта не бар")!!
        assertEquals(LocalIntent.ListMessages, act(hit, "ватсапта не бар"))
        lp.forget(saved.keys.first())
        assertNull(lp.lookup("ватсапта не бар"))
    }

    @Test fun jsonReaderIsStrict() {
        assertNull(LlmJson.parse("{\"a\":1,}"))
        assertNull(LlmJson.parse("{\"a\":1.5}"))
        assertEquals(mapOf("a" to "x\"y"), LlmJson.parse("{\"a\":\"x\\\"y\"}"))
        assertEquals("\"a\\\\b\\\"c\"", LlmJson.quote("a\\b\"c"))
    }
}
