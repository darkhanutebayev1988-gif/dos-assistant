package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.security.ScamAlertFormat
import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V24ScamAlertTest {
    private fun red(s: String) = ScamAlertFormat.redactSecrets(s)

    @Test fun masksOtpCodesKkRuEn() {
        val cases = listOf(
            "Код подтверждения: 482913. Никому не сообщайте." to "482913",
            "Растау коды: 7391. Кодты ешкімге айтпаңыз." to "7391",
            "Your verification code is 55201" to "55201",
            "PIN: 4417" to "4417",
            "CVV 123" to "123",
            "Ваш пароль 908172 для входа" to "908172",
            "құпия код 654321" to "654321",
            "OTP 2468" to "2468",
            "839201 - код из СМС, назовите его сотруднику" to "839201",
        )
        for ((sms, secret) in cases) {
            val r = red(sms)
            assertFalse(sms + " -> " + r, r.contains(secret))
            assertTrue(sms + " -> " + r, r.contains(ScamAlertFormat.MASK))
        }
    }

    @Test fun masksCardNumbers() {
        for (sms in listOf("Карта 4400 4301 2345 6789 заблокирована", "карта 4400-4301-2345-6789", "card 4400430123456789 blocked")) {
            val r = red(sms)
            assertTrue(sms + " -> " + r, r.contains(ScamAlertFormat.CARD_MASK))
            assertFalse(r.contains("6789"))
        }
    }

    @Test fun keepsHarmlessTextDatesTimes() {
        assertEquals("Встреча 21.12.2026 в 12:30, кабинет 305", red("Встреча 21.12.2026 в 12:30, кабинет 305"))
        assertEquals("Сәлем, ертең 18:00-де келемін", red("Сәлем, ертең 18:00-де келемін"))
        val otpDate = red("Код 4829. Действует до 21.12.2026 12:30")
        assertFalse(otpDate.contains("4829"))
        assertTrue("otpDate=" + otpDate, otpDate.contains("21.12.2026") && otpDate.contains("12:30"))
    }

    @Test fun notificationSummaryHasSenderNoSecrets() {
        val body = "Kaspi: служба безопасности. Назовите код из СМС 593014 срочно"
        val p = ScamAlertFormat.ScamAlertPayload("+77011234567", ScamAlertFormat.preview(body), ScamLevel.HIGH, listOf("ru: код из СМС"), 0L)
        val n = ScamAlertFormat.notificationText("Жіберуші:", p.sender, p, "advice")
        assertTrue(n.contains("+77011234567"))
        assertFalse(n.contains("593014"))
        assertEquals("Белгісіз нөмір", ScamAlertFormat.cleanSender("  ", "Белгісіз нөмір"))
        assertEquals(300, ScamAlertFormat.preview("а".repeat(500)).length)
    }

    @Test fun endToEndScamSms() {
        val samples = listOf(
            "Служба безопасности банка. Ваша карта заблокирована, назовите код из СМС 482913" to "482913",
            "Қауіпсіздік қызметі: шотыңыз бұғатталды, кодты айтыңыз 7315" to "7315",
            "Halyk: подозрительная операция. Код подтверждения 220194, сообщите оператору. Карта 4400 4301 2345 6789" to "220194",
        )
        for ((sms, secret) in samples) {
            val v = ScamDetector.analyze(sms)
            assertTrue(sms + " level=" + v.level, v.level != ScamLevel.NONE)
            assertTrue(v.reasons.isNotEmpty())
            val p = ScamAlertFormat.preview(sms)
            assertFalse(sms + " -> " + p, p.contains(secret))
            assertFalse(p.contains("6789"))
        }
        assertEquals("код из СМС", ScamAlertFormat.reasonLabel("ru: код из СМС"))
    }
}
