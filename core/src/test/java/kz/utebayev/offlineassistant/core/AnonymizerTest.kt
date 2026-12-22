package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.security.Anonymizer
import kz.utebayev.offlineassistant.core.security.PiiType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnonymizerTest {
    private val a = Anonymizer()

    private fun types(text: String, anon: Anonymizer = a) = anon.anonymize(text).redactions.map { it.type }.toSet()

    @Test fun phonesInKazakhFormats() {
        for (p in listOf("+7 701 123 45 67", "87011234567", "8 (701) 123-45-67", "+77011234567")) {
            val r = a.anonymize("Нөмірім " + p + " хабарласыңыз")
            assertFalse(p, r.text.contains("1234") || r.text.contains("123 45"))
            assertTrue(p, PiiType.PHONE in r.redactions.map { it.type })
        }
    }

    @Test fun email() {
        val r = a.anonymize("Жазыңыз: someone.test@example.com")
        assertEquals("Жазыңыз: [EMAIL_1]", r.text)
    }

    @Test fun iin12Digits() {
        val r = a.anonymize("ЖСН 990101300123, ИИН: 900101400555")
        assertFalse(r.text.contains("990101300123"))
        assertEquals(2, r.counts[PiiType.IIN])
    }

    @Test fun cardNumbersWithLuhn() {
        val r = a.anonymize("Карта 4111 1111 1111 1111 және 5555-5555-5555-4444")
        assertEquals(2, r.counts[PiiType.CARD])
        assertFalse(r.text.contains("4111"))
    }

    @Test fun ibanKz() {
        assertTrue(PiiType.IBAN in types("Шот KZ86125KZT5004100100"))
    }

    @Test fun contactNamesIncludingKazakhSuffixes() {
        val anon = Anonymizer(listOf("Асан Бекұлы", "Айгүл"))
        val r = anon.anonymize("Асанға және Айгүлге айт, Асан Бекұлы келеді")
        assertFalse(r.text, r.text.contains("Асан"))
        assertFalse(r.text, r.text.contains("Айгүл"))
        assertTrue(r.counts[PiiType.NAME]!! >= 2)
    }

    @Test fun patronymicNamesWithoutContacts() {
        val r = a.anonymize("Науқас Иванов Иван Иванович бас ауруына шағымданады")
        assertFalse(r.text, r.text.contains("Иванович"))
        assertTrue(PiiType.NAME in r.redactions.map { it.type })
    }

    @Test fun addressesKazakhAndRussian() {
        val kk = a.anonymize("Мекенжай: Қарағанды, Абай көшесі 12, 5 пәтер")
        assertFalse(kk.text, kk.text.contains("Абай көшесі"))
        val ru = a.anonymize("Адрес: ул. Абая, д. 12, кв. 5")
        assertFalse(ru.text, ru.text.contains("Абая"))
        assertTrue(PiiType.ADDRESS in ru.redactions.map { it.type })
    }

    @Test fun medicalIdentifiers() {
        val r = a.anonymize("медкарта №12345, история болезни № 778/2026, полис 7700123")
        assertEquals(r.text, 3, r.counts[PiiType.MEDICAL_ID])
        assertFalse(r.text.contains("12345"))
    }

    @Test fun samValueSamePlaceholder() {
        val r = a.anonymize("87011234567 және тағы да 87011234567")
        assertEquals("[PHONE_1] және тағы да [PHONE_1]", r.text)
        assertEquals(1, r.redactions.size)
    }

    @Test fun cleanClinicalQuestionUnchanged() {
        val q = "Бас ауруының қандай түрлері бар және мигреньді қалай ажыратады?"
        assertEquals(q, a.anonymize(q).text)
    }
}
