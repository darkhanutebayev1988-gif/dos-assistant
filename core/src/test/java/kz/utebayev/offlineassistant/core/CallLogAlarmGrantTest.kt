package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.calls.CallEntry
import kz.utebayev.offlineassistant.core.calls.CallLogFormat
import kz.utebayev.offlineassistant.core.calls.CallType
import kz.utebayev.offlineassistant.core.policy.ActionGate
import kz.utebayev.offlineassistant.core.policy.GateDecision
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.stage4.GrantDecision
import kz.utebayev.offlineassistant.core.stage4.GrantKind
import kz.utebayev.offlineassistant.core.stage4.StandingGrants
import kz.utebayev.offlineassistant.core.voice.VoiceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CallLogAlarmGrantTest {
    private val p = IntentParser()
    private fun voice(s: String) = p.parse(VoiceText.normalize(s, listOf("дос")))

    @Test fun callLogQuestionsInThreeLanguages() {
        listOf("маған кім звондады, қарашы, қандай нөмір", "кім звондады", "кім қоңырау шалды", "маған кім қоңырау шалды",
            "соңғы қоңыраулар", "пропущенные", "кто звонил", "кто мне звонил", "who called me", "missed calls", "recent calls",
            "дос кім звондады").forEach { assertEquals(it, LocalIntent.ListCalls, voice(it)) }
        listOf("соған қайта шал", "қайта қоңырау шал", "перезвони", "перезвони ему", "call back", "call them back")
            .forEach { assertEquals(it, LocalIntent.CallBack, voice(it)) }
        assertEquals(LocalIntent.Call("87011234567"), p.parse("қоңырау шал 87011234567"))
        assertEquals(LocalIntent.Call("87011234567"), p.parse("перезвони 87011234567"))
    }

    @Test fun bellAlarmAndVoskDigits() {
        val a12 = LocalIntent.SetAlarm(12, 0, null)
        assertEquals(a12, voice("қоңырауды сағат 12 0 0-ге қойшы"))
        assertEquals(a12, voice("қоңырауды сағат он екі нөл нөлге қойшы"))
        assertEquals(a12, voice("қоңырауды сағат он екіге қойыңыз"))
        assertEquals(a12, voice("сағат он екіге оятқыш қой"))
        assertEquals(a12, voice("оятқыш сағат он екі"))
        assertEquals(LocalIntent.SetAlarm(7, 30, null), voice("оятқыш 7 30"))
        assertEquals(LocalIntent.SetAlarm(7, 30, null), voice("оятқышты 7 30-ға қойшы"))
        assertEquals(LocalIntent.SetAlarm(7, 5, null), voice("будильник на 7 0 5"))
        assertEquals(LocalIntent.SetAlarm(6, 45, null), voice("дос оятқыш алты қырық бесте"))
    }

    @Test fun callLogOrderAndGate() {
        val e = listOf(
            CallEntry("1", null, 100, CallType.OUTGOING), CallEntry("2", "A", 200, CallType.MISSED),
            CallEntry("3", null, 300, CallType.INCOMING), CallEntry("4", null, 50, CallType.MISSED),
            CallEntry("5", null, 400, CallType.OUTGOING), CallEntry("6", null, 10, CallType.INCOMING),
        )
        val r = CallLogFormat.recent(e, 5)
        assertEquals(listOf("2", "4", "5", "3", "1"), r.map { it.number })
        assertEquals("3", CallLogFormat.lastCaller(e)?.number)
        val deny = BankingDenylist(emptyList())
        assertEquals(GateDecision.Allow, ActionGate.evaluate(LocalIntent.ListCalls, Origin.OWNER_VOICE, deny))
        assertEquals(GateDecision.RequireBiometric, ActionGate.evaluate(LocalIntent.CallBack, Origin.OWNER_VOICE, deny))
        assertTrue(ActionGate.evaluate(LocalIntent.CallBack, Origin.INCOMING_MESSAGE, deny) is GateDecision.Deny)
    }

    @Test fun onlineGrantNeverCoversMoneyOrCodes() {
        val g = StandingGrants()
        assertEquals(GrantDecision.AskOwner, g.decide(GrantKind.ONLINE_AI, "online_ai_auto", 1, false, false))
        g.grant(GrantKind.ONLINE_AI, "online_ai_auto", 1)
        assertEquals(GrantDecision.Allowed(false), g.decide(GrantKind.ONLINE_AI, "online_ai_auto", 2, false, false))
        assertTrue(g.decide(GrantKind.ONLINE_AI, "online_ai_auto", 2, true, false) is GrantDecision.Refused)
        // the online grant is not a reply grant
        assertEquals(GrantDecision.AskOwner, g.decide(GrantKind.DICTATED_REPLY, "online_ai_auto", 2, false, false))
        g.revoke(GrantKind.ONLINE_AI, "online_ai_auto")
        assertEquals(GrantDecision.AskOwner, g.decide(GrantKind.ONLINE_AI, "online_ai_auto", 3, false, false))
    }
}
