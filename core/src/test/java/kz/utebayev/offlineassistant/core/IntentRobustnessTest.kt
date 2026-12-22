package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.policy.CommandNorm
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.voice.VoiceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentRobustnessTest {
    private val p = IntentParser()
    private fun voice(s: String) = p.parse(VoiceText.normalize(s, listOf("дос")))

    @Test fun whatsappSpellingsNormalizeToOneToken() {
        listOf("whatsapp", "WhatsApp-қа", "whats app", "вотсап", "ватсапқа", "уатсаптан", "вацап", "ватсаб", "WA", "whatsapp-та")
            .forEach { assertEquals(it, "ватсап", CommandNorm.normalize(it)) }
        assertEquals("маған ватсап кім жазды", CommandNorm.normalize("Маған whatsapp-қа кім жазды?"))
    }

    @Test fun messageQuestionsInThreeLanguages() {
        listOf(
            "маған whatsapp-қа кім жазды?", "whatsapp-қа хабарлама келді ме?", "ватсапқа кім жазды", "WhatsApp-та кім жазды",
            "whats app хабарлама келді ме", "вотсапқа кім жазды", "уатсаптан хабар келді ме", "вацапқа кім жазды", "ватсабқа хабарлама келді ме",
            "WA-ға кім жазды", "кім жазды", "маған кім жазды", "хабарлама келді ме", "хабар келді ме", "сообщение келді ме",
            "соңғы хабарлар", "соңғы хабарламалар", "соңғы хабарларды оқып бер", "оқып бер", "хабарларды оқып бер",
            "кто написал", "кто мне написал", "есть сообщения?", "есть ли новые сообщения", "последние сообщения",
            "who messaged me", "who messaged me on whatsapp", "any messages?", "any new messages", "recent messages",
            "дос маған whatsapp-қа кім жазды",
        ).forEach { assertEquals(it, LocalIntent.ListMessages, voice(it)) }
        // replies still win and keep their text
        assertEquals(LocalIntent.ReplyMessage("Айгүл", "Жақсы, кім жазды?"), p.parse("Айгүлге жауап бер: Жақсы, кім жазды?"))
        assertEquals(LocalIntent.ReplyMessage(null, "жақсы"), p.parse("жауап бер: жақсы"))
    }

    @Test fun callLogRobustness() {
        listOf("маған кім звондады, қарашы, қандай нөмір", "кім қоңырау шалды", "маған кім звондады?", "соңғы қоңыраулар",
            "пропущенные", "кто звонил", "кто мне звонил?", "who called me", "kim zvondady", "kim qonyrau shaldy", "пропущенные звонки")
            .forEach { assertEquals(it, LocalIntent.ListCalls, voice(it)) }
        listOf("соған қайта шал", "перезвони", "call back").forEach { assertEquals(it, LocalIntent.CallBack, voice(it)) }
        assertEquals(LocalIntent.Call("+87011234567"), p.parse("қоңырау шал +87011234567"))
    }

    @Test fun alarmRobustness() {
        val a12 = LocalIntent.SetAlarm(12, 0, null)
        listOf("оятқышты сағат 12-ге қойшы", "будильник сағат 12-ге қой", "қоңырауды сағат 12-ге қойшы", "қоңырауды сағат 12:00-ге қойшы",
            "оятқыш 12:00", "оятқыш 12 0 0", "қоңырауды сағат 12 0 0-ге қойшы", "будильник на 12:00", "разбуди в 12", "alarm 12:00",
            "оятқыш сағат он екі", "oyatqysh 12:00", "budilnik na 12", "12:00-ге оятқыш қой", "қоңырауды сағат он екі нөл нөлге қойшы")
            .forEach { assertEquals(it, a12, p.parse(it)) }
        assertEquals(LocalIntent.SetAlarm(7, 30, null), p.parse("оятқыш 7 30"))
        assertNotEquals(a12, p.parse("қоңырау шал 87011234567"))
        assertTrue(p.parse("қоңырау шал 87011234567") is LocalIntent.Call)
    }
}
