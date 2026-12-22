package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.android.WhatsAppCaller
import kz.utebayev.offlineassistant.core.policy.FollowUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V8WhatsAppTest {
    @Test fun phoneNumbersBecomeInternationalDigits() {
        assertEquals("77011234567", WhatsAppCaller.e164Digits("8 (701) 123-45-67"))
        assertEquals("77011234567", WhatsAppCaller.e164Digits("+7 701 123 45 67"))
        assertEquals("77011234567", WhatsAppCaller.e164Digits("7011234567"))
        assertEquals("77011234567", WhatsAppCaller.e164Digits("77011234567"))
        assertNull(WhatsAppCaller.e164Digits("12345"))
    }

    @Test fun retryFollowUpsAreRecognised() {
        for (t in listOf("иә, орнатылған", "иә орнатылған", "да, установлен", "қайта көр", "тағы байқа", "попробуй ещё", "try again"))
            assertTrue(t, FollowUp.isRetry(t))
        assertFalse(FollowUp.isRetry("ватсапта кім жазды"))
        assertFalse(FollowUp.isRetry("таңертең жетіде оятшы"))
    }
}
