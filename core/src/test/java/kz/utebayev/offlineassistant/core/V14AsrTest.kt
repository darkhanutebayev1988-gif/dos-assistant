package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.contacts.ContactMatcher
import kz.utebayev.offlineassistant.core.contacts.NameWords
import kz.utebayev.offlineassistant.core.contacts.TrustedRules
import kz.utebayev.offlineassistant.core.policy.AlarmPhrase
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.voice.AsrChooser
import kz.utebayev.offlineassistant.core.voice.AsrText
import kz.utebayev.offlineassistant.core.voice.AsrVocab
import kz.utebayev.offlineassistant.core.voice.VoiceText
import kz.utebayev.offlineassistant.core.voice.VoskJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V14AsrTest {
    private val p = IntentParser()
    private val names = listOf(1L to "Береке Жүрегімнің Қуанышы", 2L to "Бауыржан", 3L to "Беркут", 4L to "Айгерім Апа")
    private fun parse(t: String) = p.parse(VoiceText.normalize(t))
    private fun q(t: String) = AsrChooser.quality(t, { parse(it) }, names)

    // ---- the real failure: «ватсаптан Берекеге видеозванок жасашы» ----
    @Test fun berekeVideoCallResolves() {
        val i = parse("ватсаптан берекеге видеозванок жасашы") as LocalIntent.WhatsAppCall
        assertTrue(i.video)
        val found = ContactMatcher.search(NameWords.cleanName(i.contact), names).confident
        assertEquals(1, found.size)
        assertEquals(1L, found[0].id)
        assertEquals(2, q("ватсаптан берекеге видеозванок жасашы"))
    }

    @Test fun garbageIsInvalid() {
        assertEquals(0, q("берекең жаңаша"))
        assertEquals(0, q("ватсаптан берекең жаңаша"))
        assertEquals(0, q(""))
    }

    // ---- choosing ----
    @Test fun grammarWinsWhenFreeIsGarbage() {
        val c = AsrChooser.choose(listOf("берекең жаңаша"), listOf("ватсаптан берекеге видеозванок жасашы [unk]")) { q(it) }
        assertEquals("grammar", c.source)
        assertEquals("ватсаптан берекеге видеозванок жасашы", c.text)
        assertTrue(c.corrected)
        assertEquals("берекең жаңаша", c.freeText)
    }

    @Test fun grammarPreferredWhenBothValid() {
        val c = AsrChooser.choose(listOf("ватсаптан берекеге видеозванок жасашы"), listOf("ватсаптан берекеге видеоқоңырау жасашы")) { q(it) }
        assertEquals("grammar", c.source)
        assertEquals("ватсаптан берекеге видеоқоңырау жасашы", c.text)
    }

    @Test fun freeWinsWhenGrammarInvalid() {
        val c = AsrChooser.choose(listOf("кешке сағат 9-ға оят"), listOf("[unk] [unk]")) { q(it) }
        assertEquals("free", c.source)
        assertEquals("кешке сағат 9-ға оят", c.text)
        assertFalse(c.corrected)
    }

    @Test fun strongFreeBeatsWeakGrammar() {
        // grammar reading names two possible contacts (weak), free reading is exact
        val two = listOf(1L to "Береке Жүрегімнің Қуанышы", 5L to "Береке Апа")
        val quality = { t: String -> AsrChooser.quality(t, { parse(it) }, two) }
        val c = AsrChooser.choose(listOf("ватсаптан береке апа звондашы"), listOf("ватсаптан береке звондашы")) { quality(it) }
        assertEquals("free", c.source)
    }

    @Test fun neitherValidFallsBackToFreeText() {
        val c = AsrChooser.choose(listOf("қандай ауа райы бүгін"), listOf("[unk] бүгін")) { q(it) }
        assertEquals("free", c.source)
        assertEquals("қандай ауа райы бүгін", c.text)
        assertFalse(c.corrected)
    }

    @Test fun alternativesAreTried() {
        val free = AsrChooser.candidates(listOf(listOf("берекең жаңаша", "ватсаптан берекеге видеозванок жасашы")))
        val c = AsrChooser.choose(free, emptyList()) { q(it) }
        assertEquals("ватсаптан берекеге видеозванок жасашы", c.text)
    }

    @Test fun segmentsAreJoinedIntoOneText() {
        val segs = listOf(listOf("таңертең", "таңғы"), listOf("сағат 6-ға", "сағат алтыға"), listOf("будильник қойшы"))
        val cand = AsrChooser.candidates(segs)
        assertEquals("таңертең сағат 6-ға будильник қойшы", cand[0])
        assertTrue("таңғы сағат 6-ға будильник қойшы" in cand)
        assertTrue(cand.size <= 6)
        assertTrue(AsrChooser.candidates(emptyList()).isEmpty())
    }

    @Test fun trustedSkipStaysStrict() {
        // «берекеге» is a fuzzy (case ending) match: it never counts as the exact trusted rule
        val found = ContactMatcher.search("берекеге", names).confident
        assertNull(TrustedRules.waExact("берекеге", found))
        assertEquals(1L, TrustedRules.waExact("береке", ContactMatcher.search("береке", names).confident)?.id)
    }

    // ---- case endings ----
    @Test fun caseEndingsMatchTheName() {
        for (w in listOf("береке", "берекеге", "берекемен", "берекең", "берекеден", "береккеге", "берекенің", "берекені")) {
            val r = ContactMatcher.search(w, names).confident
            assertEquals(w, 1, r.size)
            assertEquals(w, 1L, r[0].id)
        }
        assertTrue(ContactMatcher.search("ватсаптан", names).confident.isEmpty())
        assertTrue(ContactMatcher.search("болат", names).confident.isEmpty())
    }

    @Test fun differentNamesDoNotMatchByEnding() {
        val r = ContactMatcher.search("бауыржанға", names).confident
        assertEquals(listOf(2L), r.map { it.id })
        assertTrue(ContactMatcher.search("беркутке", names).confident.all { it.id == 3L })
    }

    // ---- alarms and time ----
    @Test fun alarmWordOrderFree() {
        assertEquals(LocalIntent.SetAlarm(6, 0, null), parse("таңертең сағат 6-ға будильник қойшы"))
        assertEquals(LocalIntent.SetAlarm(6, 0, null), parse("таңертең сағат алты ға будильник қойшы"))
        assertEquals(LocalIntent.SetAlarm(21, 0, null), parse("кешке сағат 9-ға оят"))
        assertEquals(LocalIntent.SetAlarm(6, 0, null), parse("на шесть утра поставь будильник"))
        assertEquals(LocalIntent.SetAlarm(19, 0, null), parse("поставь будильник на 7 вечера"))
        assertEquals(LocalIntent.SetAlarm(7, 30, null), parse("будильник қой сағат 7:30"))
        assertEquals(LocalIntent.SetAlarm(7, 0, "жұмысқа бару"), parse("будильник 7-ге жұмысқа бару"))
    }

    @Test fun timeOnlyParses() {
        assertEquals(AlarmPhrase.Time(21, 0), AlarmPhrase.parse("кешке 9-ға")?.time)
        assertEquals(AlarmPhrase.Time(6, 0), AlarmPhrase.parse("сағат 6-ға")?.time)
        assertEquals(AlarmPhrase.Time(0, 30), AlarmPhrase.parse("түнде 12:30")?.time)
        assertNull(AlarmPhrase.parse("ватсап 6-ға"))
        assertNull(AlarmPhrase.parse("6-ға 7-ге"))
    }

    @Test fun fragmentsMergeWithinTenSeconds() {
        assertEquals("сағат 6-ға будильник қойшы", AlarmPhrase.merge("сағат 6-ға", 4_000, "будильник қойшы"))
        assertEquals("будильник қойшы кешке 9-ға", AlarmPhrase.merge("будильник қойшы", 9_000, "кешке 9-ға"))
        assertNull(AlarmPhrase.merge("сағат 6-ға", 11_000, "будильник қойшы"))
        assertNull(AlarmPhrase.merge("сағат 6-ға", 3_000, "сағат 7-ге"))
        assertNull(AlarmPhrase.merge("сәлем", 3_000, "будильник қойшы"))
        val merged = AlarmPhrase.merge("кешке 9-ға", 2_000, "будильник қойшы")!!
        assertEquals(LocalIntent.SetAlarm(21, 0, null), p.parse(merged))
    }

    @Test fun fragmentKinds() {
        assertEquals(AlarmPhrase.Fragment.ALARM_ONLY, AlarmPhrase.fragment("будильник қойшы"))
        assertEquals(AlarmPhrase.Fragment.TIME_ONLY, AlarmPhrase.fragment("сағат 6-ға"))
        assertNull(AlarmPhrase.fragment("таңертең сағат 6-ға будильник қойшы"))
        assertNull(AlarmPhrase.fragment("6"))
    }

    // ---- model gate ----
    @Test fun shortInputSkipsTheModel() {
        assertFalse(AsrText.meaningful("сызбаны звондап"))
        assertFalse(AsrText.meaningful("6-ға бут"))
        assertFalse(AsrText.meaningful("жаңаша"))
        assertTrue(AsrText.meaningful("ертең дәрігерге баруым керек екенін еске сал"))
        assertTrue(AsrText.meaningful("ауа райын көрсетші"))
    }

    // ---- vocabulary ----
    @Test fun vocabularyHasCommandsNamesAndUnk() {
        val v = AsrVocab.build("kk", listOf("Береке Жүрегімнің Қуанышы", "Айгерім Апа"), listOf("Береке Жүрегімнің Қуанышы"))
        for (w in listOf("ватсаптан", "видеозванок", "звандашы", "жасашы", "будильник", "қойшы", "оятшы", "таңертең", "кешке", "сағат", "алтыға", "жетіде", "жиырма", "отыз", "қырық", "елу", "жарты", "береке", "берекеге", "берекемен", "берекең".removeSuffix("ң") + "ге", "айгерім"))
            assertTrue(w, w in v)
        assertTrue(v.size <= AsrVocab.MAX_WORDS)
        val json = AsrVocab.grammarJson(v)
        assertTrue(json.startsWith("[\"") && json.endsWith("\"[unk]\"]"))
        assertFalse(json.contains("\\"))
    }

    @Test fun vocabularyRussianAndCap() {
        val ru = AsrVocab.build("ru", listOf("Марат"), emptyList())
        for (w in listOf("будильник", "поставь", "утра", "вечера", "шесть", "марат", "позвони")) assertTrue(w, w in ru)
        val many = (1..4000).map { "Имя" + "абвгде".random() + it }
        assertTrue(AsrVocab.build("kk", many, many).size <= AsrVocab.MAX_WORDS)
    }

    @Test fun voskAlternativesParsing() {
        val j = "{\"alternatives\":[{\"confidence\":250.1,\"text\":\"берекең жаңаша\"},{\"confidence\":240.0,\"text\":\"берекеге жаңаша\"},{\"confidence\":1.0,\"text\":\"\"}]}"
        assertEquals(listOf("берекең жаңаша", "берекеге жаңаша"), VoskJson.alternatives(j))
        assertEquals(listOf("сәлем"), VoskJson.alternatives("{\"text\" : \"сәлем\"}"))
        assertTrue(VoskJson.alternatives("{\"text\" : \"\"}").isEmpty())
        assertTrue(VoskJson.alternatives(null).isEmpty())
        assertNotNull(VoskJson.text(j))
    }
}
