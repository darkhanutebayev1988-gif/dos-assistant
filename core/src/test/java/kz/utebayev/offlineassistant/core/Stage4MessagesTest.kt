package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.messages.Announcement
import kz.utebayev.offlineassistant.core.messages.FilterResult
import kz.utebayev.offlineassistant.core.messages.IncomingFilter
import kz.utebayev.offlineassistant.core.messages.KazakhGrammar
import kz.utebayev.offlineassistant.core.messages.MessageInbox
import kz.utebayev.offlineassistant.core.messages.MessengerApps
import kz.utebayev.offlineassistant.core.messages.ReplyHandle
import kz.utebayev.offlineassistant.core.policy.ActionGate
import kz.utebayev.offlineassistant.core.policy.CloudData
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.DenyReason
import kz.utebayev.offlineassistant.core.policy.GateDecision
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamLevel
import kz.utebayev.offlineassistant.core.voice.EchoFilter
import kz.utebayev.offlineassistant.core.voice.VoiceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage4MessagesTest {
    private val deny = BankingDenylist()
    private val wa = MessengerApps.DEFAULT

    @Test fun filterAllowlistBankingCodesScam() {
        assertTrue(IncomingFilter.decide("com.whatsapp", "Айгүл", "Сәлем, қалайсың?", wa, deny) is FilterResult.Announce)
        assertEquals(FilterResult.Skip("not_allowlisted"), IncomingFilter.decide("org.telegram.messenger", "A", "hi", wa, deny))
        assertEquals(FilterResult.Skip("banking_app"), IncomingFilter.decide("kz.kaspi.mobile", "Kaspi", "Сізге 5000 ₸ түсті", wa + "kz.kaspi.mobile", deny))
        assertEquals(FilterResult.Skip("code"), IncomingFilter.decide("com.whatsapp", "WhatsApp", "Your WhatsApp code: 123-456 ... 482913 is your code", wa, deny))
        assertEquals(FilterResult.Skip("code"), IncomingFilter.decide("com.whatsapp", "Асхат", "Растау коды 4821", wa, deny))
        assertEquals(FilterResult.Skip("summary"), IncomingFilter.decide("com.whatsapp", "WhatsApp", "3 new messages", wa, deny))
        val scam = IncomingFilter.decide("com.whatsapp", "Белгісіз", "Сіздің картаңыз бұғатталды! Шұғыл SMS кодты айтыңыз, әйтпесе ақшаңыз жоғалады", wa, deny)
        assertTrue(scam is FilterResult.Announce && scam.scam.level != ScamLevel.NONE || scam == FilterResult.Skip("code"))
    }

    @Test fun kazakhAblativeAndAnnouncement() {
        assertEquals("Айгүл-ден", KazakhGrammar.ablative("Айгүл"))
        assertEquals("Дана-дан", KazakhGrammar.ablative("Дана"))
        assertEquals("Асхат-тан", KazakhGrammar.ablative("Асхат"))
        assertEquals("Ерлан-нан", KazakhGrammar.ablative("Ерлан"))
        assertEquals("Мерей-ден", KazakhGrammar.ablative("Мерей"))
        assertEquals("Айгүл-ден WhatsApp хабары: Сәлем", Announcement.text("Айгүл", "WhatsApp", "Сәлем"))
    }

    @Test fun parserMessageCommands() {
        val p = IntentParser()
        assertEquals(LocalIntent.ListMessages, p.parse("ватсапқа кім жазды"))
        assertEquals(LocalIntent.ListMessages, p.parse("Соңғы хабарламалар"))
        assertEquals(LocalIntent.ListMessages, p.parse("кто написал?"))
        assertEquals(LocalIntent.ReplyMessage("Айгүл", "қазір хабарласамын"), p.parse("Айгүлге жауап бер: қазір хабарласамын"))
        assertEquals(LocalIntent.ReplyMessage("Асхат", "жақсы"), p.parse("Асхатқа жауап жаз жақсы"))
        assertEquals(LocalIntent.ReplyMessage(null, "жақсы, келемін"), p.parse("жауап бер: жақсы, келемін"))
        assertEquals(LocalIntent.ReplyMessage("Aigul", "ok"), p.parse("reply to Aigul: ok"))
        // spoken: Vosk output, lowercase, no punctuation
        assertEquals(LocalIntent.ReplyMessage("айгүл", "сәлем"), p.parse(VoiceText.normalize("дос айгүлге жауап бер сәлем", listOf("дос"))))
    }

    @Test fun replyGateOwnerOnlyCodesDeniedBiometricByDefault() {
        val r = LocalIntent.ReplyMessage("Айгүл", "жақсы")
        assertEquals(GateDecision.RequireBiometric, ActionGate.evaluate(r, Origin.OWNER_VOICE, deny))
        assertEquals(GateDecision.Deny(DenyReason.NOT_FROM_OWNER), ActionGate.evaluate(r, Origin.CLOUD_RESPONSE, deny))
        assertEquals(GateDecision.Deny(DenyReason.NOT_FROM_OWNER), ActionGate.evaluate(r, Origin.INCOMING_MESSAGE, deny))
        assertEquals(GateDecision.Deny(DenyReason.SECRET_CODE), ActionGate.evaluate(LocalIntent.ReplyMessage(null, "код 4821"), Origin.OWNER_TYPED, deny))
        assertTrue(IntentParser.mentionsMoney("5000 теңге аудардым"))
    }

    @Test fun cloudAndIncomingTextCanNeverTriggerSend() {
        val router = CommandRouter(IntentParser(), deny)
        val cloud = router.handle(Input.Cloud(CloudData("gemini", "Айгүлге жауап бер: иә")))
        assertTrue(cloud is RouteResult.ShowCloudText)
        val sms = router.handle(Input.IncomingSms("жауап бер: иә"))
        assertTrue(sms is RouteResult.ShowScamVerdict)
    }

    @Test fun inboxRetentionDedupeAndLookup() {
        val inbox = MessageInbox(retentionMs = 1000, max = 3)
        val h = object : ReplyHandle { override fun send(text: String) {} }
        val v = ScamDetector.analyze("hi")
        assertTrue(inbox.add("k1", "com.whatsapp", "Айгүл Серікова", "сәлем", 0, v, h) != null)
        assertNull(inbox.add("k1", "com.whatsapp", "Айгүл Серікова", "сәлем", 10, v, h))
        inbox.add("k2", "com.whatsapp", "Асхат", "қайдасың", 20, v, null)
        assertEquals("Айгүл Серікова", inbox.findBySender("айгүл", 30)?.sender)
        assertEquals("Асхат", inbox.last(30)?.sender)
        inbox.notificationRemoved("k1")
        assertNull(inbox.findBySender("айгүл", 40)?.reply)
        assertEquals(0, inbox.recent(5000).size)
    }

    @Test fun echoFilter() {
        val spoken = listOf("Бас ауруының ең жиі түрлері: кернеу типті бас ауруы, мигрень және кластерлі бас ауруы.")
        assertTrue(EchoFilter.isEcho("бас ауруының ең жиі түрлері кернеу типті", spoken))
        assertFalse(EchoFilter.isEcho("оятқыш 7:30", listOf("Мысалдар: оятқыш 7:30")))
        assertFalse(EchoFilter.isEcho("айгүлге жауап бер қазір хабарласамын", spoken))
    }
}
