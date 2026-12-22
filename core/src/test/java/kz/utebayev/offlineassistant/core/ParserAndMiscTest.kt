package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.audit.AuditChain
import kz.utebayev.offlineassistant.core.audit.AuditEntry
import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserAndMiscTest {
    private val p = IntentParser()

    @Test fun parsesLocalIntents() {
        assertEquals(LocalIntent.SetAlarm(7, 30, null), p.parse("оятқыш 7:30"))
        assertEquals(LocalIntent.SetAlarm(6, 0, null), p.parse("будильник на 6"))
        assertEquals(LocalIntent.Reminder(10, "су іш"), p.parse("еске сал 10 минуттан кейін су іш"))
        assertEquals(LocalIntent.Reminder(120, "позвонить маме"), p.parse("напомни через 2 часа позвонить маме"))
        assertEquals(LocalIntent.OpenApp("Telegram"), p.parse("Telegram аш"))
        assertEquals(LocalIntent.DraftSms("+77011234567", "Сәлем!"), p.parse("смс +77011234567 Сәлем!"))
        assertEquals(LocalIntent.Call("+77011234567"), p.parse("қоңырау шал +7 701 123 45 67"))
        assertEquals(LocalIntent.AskCloud("мигрень деген не"), p.parse("сұра: мигрень деген не"))
        assertTrue(p.parse("ақша аудар 5000 теңге") is LocalIntent.MoneyRequest)
        assertNull(p.parse("бүгін ауа райы жақсы"))
    }

    @Test fun bareAskPromptsForQuestion() {
        for (q in listOf("сұра", "Сұра:", "ask", "спроси", " ии ")) assertEquals(q, LocalIntent.AskNeedsQuestion, p.parse(q))
        assertEquals(LocalIntent.AskCloud("мигрень деген не"), p.parse("сұра: мигрень деген не"))
    }

    @Test fun bankingDenylist() {
        val d = BankingDenylist(listOf("com.example.mywallet2"))
        assertTrue(d.isDenied("kz.kaspi.mobile", "Kaspi.kz"))
        assertTrue(d.isDenied("kz.something.app", "Halyk Homebank"))
        assertTrue(d.isDenied("com.example.mywallet2", "X"))
        assertFalse(d.isDenied("org.telegram.messenger", "Telegram"))
    }

    @Test fun auditChainDetectsTampering() {
        var prev = AuditChain.GENESIS
        val list = (1L..3L).map { i ->
            val h = AuditChain.hash(prev, i, "c", "e", "d" + i)
            AuditEntry(i, i, "c", "e", "d" + i, prev, h).also { prev = h }
        }
        assertNull(AuditChain.firstBroken(list))
        val tampered = list.toMutableList().also { it[1] = it[1].copy(detail = "changed") }
        assertEquals(2L, AuditChain.firstBroken(tampered))
        assertEquals(3L, AuditChain.firstBroken(listOf(list[0], list[2]))) // deletion detected at the next entry
    }

    @Test fun assistantNames() {
        assertEquals("Ақыл", AssistantNames.normalize("  Ақыл "))
        assertEquals("Алтын Бүркіт", AssistantNames.normalize("Алтын   Бүркіт"))
        assertNull(AssistantNames.normalize("A"))
        assertNull(AssistantNames.normalize("<script>"))
        assertEquals(listOf("Ақыл", "ақыл"), AssistantNames.wakeWordsFor("Ақыл"))
    }
}
