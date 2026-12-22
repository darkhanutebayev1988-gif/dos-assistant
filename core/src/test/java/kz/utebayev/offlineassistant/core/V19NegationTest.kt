package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.voice.WakeCommandFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V19NegationTest {
    private val p = IntentParser()

    @Test fun negatedReadingTurnsAnnouncingOff() {
        listOf(
            "ватсаптан сообщение оқыма.", "ватсаптан сообщение оқыма", "Ей, Дос, ватсаптан сообщение оқыма",
            "оқымай ақ қой, оқитын кезде өзім айтамын", "оқымай-ақ қой", "оқымай ақ қой",
            "хабарлама оқыма", "хабарламаны оқымашы", "хабарлама оқымаңыз", "сообщение не читай", "не читай сообщения",
            "не читай ватсап", "сообщения не читай", "не надо читать сообщения", "перестань читать сообщения", "хватит читать",
            "оқып отырма", "оқуды тоқтат", "хабарламаны оқып берме", "өзім айтқанда ғана оқы", "айтпай-ақ қой",
            "don't read messages", "do not read my messages", "stop reading messages",
        ).forEach {
            assertEquals(it, LocalIntent.SetAnnounce(false), p.parse(it))
            assertNotEquals(it, LocalIntent.ListMessages, p.parse(it))
        }
    }

    @Test fun positiveReadingStillLists() {
        listOf("ватсаптан сообщение оқы", "соңғы хабарламаларды оқы", "кім жазды", "ватсапқа кім жазды", "Соңғы хабарламалар",
            "кто написал?", "оқып бер", "прочитай сообщения", "read my messages", "whatsapp-қа хабарлама келді ме?")
            .forEach { assertEquals(it, LocalIntent.ListMessages, p.parse(it)) }
    }

    @Test fun announceOnStillWorks() {
        listOf("ватсапқа біреу хабар жазса айт!", "біреу жазса айт", "хабар келсе айт", "tell me when someone messages")
            .forEach { assertEquals(it, LocalIntent.SetAnnounce(true), p.parse(it)) }
        listOf("айтпа", "ватсап хабарларын айтпа", "хабарлауды тоқтат", "не сообщай")
            .forEach { assertEquals(it, LocalIntent.SetAnnounce(false), p.parse(it)) }
    }

    @Test fun otherNegatedCommandsDoNotRunThePositiveAction() {
        listOf("қоңырау шалма +77011234567", "+77011234567 қоңырау шалма", "7:30 оятпа", "еске салма 10 минуттан кейін су іш",
            "берекеге ватсаптан қоңырау шалма", "берекеге ватсаптан видеоқоңырау жасама", "қайта шалма",
            "соңғы қоңырауларды көрсетпе", "не звони береке ватсаптан", "don't call mom")
            .forEach { assertEquals(it, null, p.parse(it)) }
    }

    @Test fun positiveCommandsUnchanged() {
        assertEquals(LocalIntent.Call("+77011234567"), p.parse("қоңырау шал +77011234567"))
        assertEquals(LocalIntent.SetAlarm(7, 30, null), p.parse("7:30 оят"))
        assertTrue(p.parse("берекеге ватсаптан қоңырау шал") is LocalIntent.WhatsAppCall)
        assertEquals(LocalIntent.CallBack, p.parse("қайта шал"))
        assertTrue(p.parse("соңғы қоңыраулар") is LocalIntent.ListCalls)
        assertTrue(p.parse("еске сал 10 минуттан кейін су іш") is LocalIntent.Reminder)
    }

    @Test fun negatedReadingIsActionableAfterWakeWord() {
        val dos = AssistantNames.wakeWordsFor("Дос")
        val parse: (String) -> Any? = { p.parse(it) }
        assertTrue(WakeCommandFilter.isActionable("Ей, Дос, ватсаптан сообщение оқыма", dos, parse))
        assertTrue(WakeCommandFilter.isActionable("ватсаптан сообщение оқыма", dos, parse))
        assertTrue(WakeCommandFilter.isActionable("сәлем дос, оқымай-ақ қой", dos, parse))
        assertFalse(WakeCommandFilter.isActionable("иә ертең барамыз ғой әрине", dos, parse))
    }
}
