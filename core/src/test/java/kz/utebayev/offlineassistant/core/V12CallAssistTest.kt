package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.contacts.CallAssistToken
import kz.utebayev.offlineassistant.core.contacts.CallAssistToken.Phase
import kz.utebayev.offlineassistant.core.contacts.CallButtons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V12CallAssistTest {
    @Test fun voiceIdsMatchAndVideoIdsDont() {
        assertTrue(CallButtons.idMatches("com.whatsapp:id/menuitem_call", false))
        assertTrue(CallButtons.idMatches("com.whatsapp.w4b:id/voice_call", false))
        assertFalse(CallButtons.idMatches("com.whatsapp:id/menuitem_call", true))
        assertTrue(CallButtons.idMatches("com.whatsapp:id/menuitem_video_call", true))
        assertFalse(CallButtons.idMatches("com.whatsapp:id/menuitem_video_call", false))
        assertFalse(CallButtons.idMatches(null, false))
        assertFalse(CallButtons.idMatches("com.other:id/menuitem_call", true))
    }

    @Test fun idCandidatesCoverBothPackages() {
        val v = CallButtons.idCandidates(false)
        assertTrue("com.whatsapp:id/menuitem_call" in v && "com.whatsapp.w4b:id/menuitem_call" in v)
        assertTrue(CallButtons.idCandidates(true).all { it.contains("video") })
    }

    @Test fun descriptionsInThreeLanguages() {
        for (d in listOf("Аудиоқоңырау", "Қоңырау", "Аудиозвонок", "Звонок", "Voice call", "voice call")) assertTrue(d, CallButtons.descMatches(d, false))
        for (d in listOf("Видеоқоңырау", "Видеозвонок", "Video call")) assertTrue(d, CallButtons.descMatches(d, true))
        // never mix voice and video
        assertFalse(CallButtons.descMatches("Видеозвонок", false))
        assertFalse(CallButtons.descMatches("Аудиозвонок", true))
        assertFalse(CallButtons.descMatches("Видеоқоңырау", false))
        // unrelated buttons
        for (d in listOf("Хабарлама", "Прикрепить", "Search", "", null)) { assertFalse("" + d, CallButtons.descMatches(d, false)); assertFalse("" + d, CallButtons.descMatches(d, true)) }
    }

    @Test fun titleMatchingIsLooseButNotBlind() {
        assertTrue(CallButtons.titleMatches("Айгерим Сапарова", "Айгерим", null))
        assertTrue(CallButtons.titleMatches("Айгерим Сапарова", "Айгерим Сапарова", null))
        assertTrue(CallButtons.titleMatches("+7 705 000 00 27", "Кто-то", "77050000027"))
        assertFalse(CallButtons.titleMatches("Бауыржан", "Айгерим", "77050000027"))
        assertFalse(CallButtons.titleMatches("", "Айгерим", null))
        assertFalse(CallButtons.titleMatches(null, "Айгерим", null))
        assertFalse(CallButtons.titleMatches("+7 701 111 11 11", "Айгерим", "77050000027"))
    }

    @Test fun confirmDialogLabels() {
        assertTrue(CallButtons.confirmLabel("Позвонить"))
        assertTrue(CallButtons.confirmLabel("Қоңырау шалу"))
        assertTrue(CallButtons.confirmLabel("Call"))
        assertFalse(CallButtons.confirmLabel("Отмена"))
        assertFalse(CallButtons.confirmLabel("Бас тарту"))
        assertFalse(CallButtons.confirmLabel(null))
    }

    @Test fun tokenIdleUntilArmedAndExpiresAfterEightSeconds() {
        val t = CallAssistToken()
        assertEquals(Phase.IDLE, t.phase(0))
        t.arm("Айгерим", "77050000027", false, 1000)
        assertEquals(Phase.ARMED, t.phase(1000))
        assertEquals(Phase.ARMED, t.phase(8999))
        assertEquals(Phase.IDLE, t.phase(9001))
        // stays expired
        assertEquals(Phase.IDLE, t.phase(9002))
    }

    @Test fun tokenIsOneShot() {
        val t = CallAssistToken()
        t.arm("A", null, true, 0)
        assertTrue(t.video)
        t.markClicked(100)
        assertEquals(Phase.CLICKED, t.phase(200))
        t.markClicked(300) // a second click must not re-open the token
        assertEquals(Phase.CLICKED, t.phase(400))
        assertEquals(Phase.IDLE, t.phase(4200)) // confirm window over
        t.markClicked(4300)
        assertEquals(Phase.IDLE, t.phase(4301))
    }

    @Test fun expiredTokenCannotBeClicked() {
        val t = CallAssistToken()
        t.arm("A", null, false, 0)
        t.markClicked(9000)
        assertEquals(Phase.IDLE, t.phase(9001))
    }

    @Test fun disarmAndRearm() {
        val t = CallAssistToken()
        t.arm("A", null, false, 0)
        t.disarm()
        assertEquals(Phase.IDLE, t.phase(10))
        t.arm("B", "123", true, 20)
        assertEquals("B", t.name)
        assertEquals(Phase.ARMED, t.phase(30))
    }
}
