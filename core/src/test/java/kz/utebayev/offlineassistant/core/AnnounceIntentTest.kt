package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.messages.Announcement
import kz.utebayev.offlineassistant.core.policy.ActionGate
import kz.utebayev.offlineassistant.core.policy.GateDecision
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnounceIntentTest {
    private val p = IntentParser()

    @Test fun turnAnnouncementsOn() {
        listOf("ватсапқа біреу хабар жазса айт!", "біреу жазса айт", "whatsapp-қа хабар келсе айт", "хабарлама келсе хабарла",
            "уатсапқа хат келсе айтшы", "скажи если напишут", "скажи, если мне напишут в ватсап", "если напишут в whatsapp, сообщи",
            "tell me when someone messages", "tell me if someone messages on whatsapp")
            .forEach { assertEquals(it, LocalIntent.SetAnnounce(true), p.parse(it)) }
    }

    @Test fun turnAnnouncementsOff() {
        listOf("айтпа", "ватсап хабарларын айтпа", "хабарлауды тоқтат", "не сообщай", "не сообщай о сообщениях", "stop announcing", "stop announcing messages")
            .forEach { assertEquals(it, LocalIntent.SetAnnounce(false), p.parse(it)) }
    }

    @Test fun listQuestionsStillList() {
        listOf("ватсапқа кім жазды", "маған whatsapp-қа кім жазды?", "whatsapp-қа хабарлама келді ме?")
            .forEach { assertEquals(it, LocalIntent.ListMessages, p.parse(it)) }
        val deny = BankingDenylist(emptyList())
        assertEquals(GateDecision.Allow, ActionGate.evaluate(LocalIntent.SetAnnounce(true), Origin.OWNER_VOICE, deny))
        assertTrue(ActionGate.evaluate(LocalIntent.SetAnnounce(true), Origin.INCOMING_MESSAGE, deny) is GateDecision.Deny)
    }

    @Test fun announcementWording() {
        assertEquals("Асқар-дан WhatsApp хабары: Сәлем", Announcement.text("Асқар", "WhatsApp", "Сәлем"))
        assertEquals("Асқар-дан WhatsApp хабары келді", Announcement.text("Асқар", "WhatsApp", "Сәлем", readText = false))
    }
}
