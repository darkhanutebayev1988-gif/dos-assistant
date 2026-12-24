package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.messages.Announcement
import kz.utebayev.offlineassistant.core.messages.FilterResult
import kz.utebayev.offlineassistant.core.messages.IncomingFilter
import kz.utebayev.offlineassistant.core.policy.ApprovalFlow
import kz.utebayev.offlineassistant.core.policy.PrepareResult
import kz.utebayev.offlineassistant.core.security.Anonymizer
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.security.ScamAlertFormat
import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 3: offline anti-scam protection (masking, combination scoring, links, sender spoofing, never read OTP aloud). */
class Phase3AntiScamTest {
    private val M = ScamAlertFormat.MASK
    private fun red(s: String) = ScamAlertFormat.redactSecrets(s)
    private fun level(t: String, sender: String? = null) = ScamDetector.analyze(t, sender).level

    // ---- (a) masking ------------------------------------------------------------------------------------------

    @Test fun masksSpacedAndDashedCodes() {
        val cases = listOf(
            "Код подтверждения: 4 8 2 9 1 3" to listOf("4 8 2 9"),
            "код: 482-913" to listOf("482-913"),
            "код: 4-8-2-9" to listOf("4-8-2-9"),
            "Your code is 12 34 56" to listOf("12 34 56"),
            "PIN-код: 12 34" to listOf("12 34"),
            "CVV: 1 2 3" to listOf("1 2 3"),
        )
        for ((sms, secrets) in cases) {
            val r = red(sms)
            for (s in secrets) assertFalse(sms + " -> " + r, r.contains(s))
            assertTrue(sms + " -> " + r, r.contains(M))
        }
    }

    @Test fun masksCodesWrittenInWords() {
        for (sms in listOf(
            "Код: четыре восемь два девять один три",
            "Кодыңыз: төрт сегіз екі тоғыз бір үш",
            "Your verification code is four eight two nine",
        )) {
            val r = red(sms)
            assertTrue(sms + " -> " + r, r.contains(M))
            assertFalse(r.contains("четыре") || r.contains("төрт") || r.contains("four"))
        }
    }

    @Test fun masksCardsOf13To19DigitsOnlyWhenLuhnValidOr16() {
        assertTrue(red("Карта 3782 822463 10005").contains(ScamAlertFormat.CARD_MASK))   // Amex 15, Luhn ok
        assertTrue(red("Карта 4222222222222").contains(ScamAlertFormat.CARD_MASK))        // 13, Luhn ok
        assertTrue(red("карта 4400-4301-2345-6789").contains(ScamAlertFormat.CARD_MASK))  // 16 as before
        assertEquals("Номер заказа 1234567890123", red("Номер заказа 1234567890123"))    // 13, not Luhn, no card context
    }

    @Test fun masksKazakhIban() {
        for (sms in listOf("Счёт KZ86125KZT5004100100", "IBAN KZ86 125K ZT50 0410 0100")) {
            val r = red(sms)
            assertFalse(sms + " -> " + r, r.contains("0010") || r.contains("125K"))
            assertTrue(r.contains(M))
        }
    }

    @Test fun masksAlphanumericPasswords() {
        assertFalse(red("пароль для входа: Ab12cd").contains("Ab12cd"))
        assertFalse(red("Пароль от Wi-Fi: qwerty123").contains("qwerty123"))
        assertFalse(red("Құпия сөз: x7Kp2m").contains("x7Kp2m"))
        assertEquals("Ваш пароль изменён", red("Ваш пароль изменён"))
    }

    @Test fun keepsHarmlessNumbersDatesPhones() {
        for (s in listOf(
            "Встреча 21.12.2026 в 12:30, кабинет 305",
            "Сәлем, ертең 18:00-де келемін",
            "Kaspi: покупка 5000 тг, магазин Small",
            "Код заказа 12.05 готов",
            "Позвоните +7 701 123 45 67, код домофона 45",
        )) assertEquals(s, red(s))
        val otpDate = red("Код 4829. Действует до 21.12.2026 12:30")
        assertFalse(otpDate.contains("4829"))
        assertTrue(otpDate.contains("21.12.2026") && otpDate.contains("12:30"))
    }

    @Test fun maskingNeverWeakensOldCases() {
        for ((sms, secret) in listOf(
            "Код подтверждения: 482913. Никому не сообщайте." to "482913",
            "Растау коды: 7391. Кодты ешкімге айтпаңыз." to "7391",
            "PIN: 4417" to "4417", "CVV 123" to "123", "OTP 2468" to "2468",
            "839201 - код из СМС, назовите его сотруднику" to "839201",
        )) assertFalse(sms, red(sms).contains(secret))
    }

    // ---- masking everywhere SMS / message text is spoken or shown ---------------------------------------------

    @Test fun spokenAnnouncementMasksCodes() {
        val spoken = Announcement.text("Kaspi", "WhatsApp", "Ваш код доступа 4 8 2 9, сообщите его", true)
        assertFalse(spoken, spoken.contains("4 8 2 9"))
        assertTrue(spoken.contains(M))
        val plain = Announcement.text("Айгүл", "WhatsApp", "Кешке келемін", true)
        assertTrue(plain.endsWith(": Кешке келемін"))
    }

    @Test fun codeMessagesAreNotAnnounced() {
        val allow = setOf("com.whatsapp")
        val deny = BankingDenylist(emptySet())
        for (t in listOf("Код подтверждения: 4 8 2 9 1 3", "Код: четыре восемь два девять", "Карта 3782 822463 10005")) {
            val d = IncomingFilter.decide("com.whatsapp", "Банк", t, allow, deny)
            assertTrue(t + " -> " + d, d is FilterResult.Skip && d.reason == "code")
        }
        assertTrue(IncomingFilter.decide("com.whatsapp", "Айгүл", "Кешке келемін", allow, deny) is FilterResult.Announce)
    }

    // ---- gateway: secrets never leave ---------------------------------------------------------------------------

    @Test fun cloudRequestWithSecretIsRefused() {
        val flow = ApprovalFlow(Anonymizer())
        for (p in listOf("Переведи это: код подтверждения 4 8 2 9 1 3", "мой IBAN KZ86125KZT5004100100, что это?", "карта 3782 822463 10005")) {
            assertEquals(p, PrepareResult.ContainsSecret, flow.prepare(p, "test"))
        }
        assertTrue(flow.prepare("Переведи на английский: сәлем", "test") is PrepareResult.Ready)
    }

    // ---- (b) detection ------------------------------------------------------------------------------------------

    @Test fun realBankOtpIsNotFlaggedAsScam() {
        for (sms in listOf(
            "Код подтверждения: 482913. Никому не сообщайте код.",
            "Kaspi Gold: код 4821. Никому не сообщайте код.",
            "Halyk: код 4821. Не сообщайте его никому, даже сотрудникам банка",
            "Код для входа в Kaspi.kz: 1234. Никому не говорите.",
            "Halyk Bank: код подтверждения 553311",
            "Растау коды: 7391. Кодты ешкімге айтпаңыз.",
            "Сіздің Kaspi кодыңыз 4821",
        )) assertEquals(sms, ScamLevel.NONE, level(sms))
    }

    @Test fun ordinaryMessagesStayClean() {
        for (sms in listOf(
            "Мама, сегодня приду поздно",
            "Сәлем, кешке кездесеміз бе?",
            "Kaspi: покупка 5000 тг, магазин Small",
            "Посылка ожидает на пункте выдачи, код получения 4821",
            "Доставка: курьер будет через 30 минут, код получения 5521",
            "Ваш заказ №48213 отправлен",
            "Зайдите на kaspi.kz",
            "Срочно позвоните мне",
            "Сайт example.shop ашылды",
        )) assertEquals(sms, ScamLevel.NONE, level(sms))
    }

    @Test fun lookalikeAndPunycodeLinksAreSuspicious() {
        for (sms in listOf(
            "egov-kz.top: обновите данные",
            "Сілтеме бойынша өтіңіз: kaspi-bonus.xyz",
            "egov.kz-secure.top/login",
            "xn--80ak6aa92e.com арқылы кіріңіз",
        )) assertTrue(sms + " " + level(sms), level(sms) != ScamLevel.NONE)
    }

    @Test fun linkPlusUrgencyPlusRequestIsHigh() {
        assertEquals(ScamLevel.HIGH, level("Срочно! Ваш бонус сгорит: kaspi-bonus.xyz, введите код"))
        assertEquals(ScamLevel.HIGH, level("Срочно перейдите по ссылке kaspi-kz.xyz и подтвердите данные"))
        assertTrue(ScamDetector.analyze("Срочно! Ваш бонус сгорит: kaspi-bonus.xyz, введите код").reasons.any { it.startsWith("combo") })
    }

    @Test fun codeAskedForOperatorIsHigh() {
        assertEquals(ScamLevel.HIGH, level("Код 4821. Сообщите его оператору"))
    }

    @Test fun knownScamsStillDetected() {
        assertEquals(ScamLevel.HIGH, level("Служба безопасности банка. Ваша карта заблокирована, назовите код из СМС 482913"))
        assertEquals(ScamLevel.HIGH, level("Кодты айтыңыз, банктің қауіпсіздік қызметінен хабарласып тұрмыз"))
        assertEquals(ScamLevel.HIGH, level("Переведите деньги на безопасный счёт"))
    }

    @Test fun senderSpoofingIsOnlyASignal() {
        assertTrue(ScamDetector.analyze("Ваш код 1234", "KASPII").reasons.contains("sender spoofing"))
        assertEquals(ScamLevel.NONE, level("Ваш код 1234", "KASPII"))
        assertFalse(ScamDetector.analyze("Ваш код 1234", "Kaspi").reasons.contains("sender spoofing"))
        assertFalse(ScamDetector.analyze("Ваш код 1234", "+77011234567").reasons.contains("sender spoofing"))
        assertEquals(ScamLevel.HIGH, level("Служба безопасности банка, назовите код", "KASPII"))
    }
}
