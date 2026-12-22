package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class ScamDetectorTest {
    private fun level(t: String) = ScamDetector.analyze(t).level

    @Test fun kazakhScams() {
        assertEquals(ScamLevel.HIGH, level("Сіздің шотыңыз бұғатталды. Кодты айтыңыз"))
        assertEquals(ScamLevel.HIGH, level("Кодты айтыңыз, банктің қауіпсіздік қызметінен хабарласып тұрмыз"))
        assertEquals(ScamLevel.HIGH, level("Шот бұғатталды, ақшаңызды қауіпсіз шотқа аударыңыз"))
    }

    @Test fun russianScams() {
        assertEquals(ScamLevel.HIGH, level("Здравствуйте, служба безопасности банка. Назовите код из СМС"))
        assertEquals(ScamLevel.HIGH, level("Ваша карта заблокирована, перейдите по ссылке bit.ly/xyz"))
        assertEquals(ScamLevel.HIGH, level("Переведите деньги на безопасный счёт"))
        assertEquals(ScamLevel.SUSPICIOUS, level("Подозрительная операция по вашему счету"))
    }

    @Test fun normalMessagesAreClean() {
        assertEquals(ScamLevel.NONE, level("Мама, сегодня приду поздно"))
        assertEquals(ScamLevel.NONE, level("Сәлем, кешке кездесеміз бе?"))
        assertEquals(ScamLevel.NONE, level("Kaspi: покупка 5000 тг, магазин Small"))
    }
}
