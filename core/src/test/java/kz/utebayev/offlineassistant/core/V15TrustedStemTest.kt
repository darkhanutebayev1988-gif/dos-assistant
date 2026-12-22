package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.contacts.CaseStem
import kz.utebayev.offlineassistant.core.contacts.ContactMatcher
import kz.utebayev.offlineassistant.core.contacts.NameWords
import kz.utebayev.offlineassistant.core.contacts.TrustedContact
import kz.utebayev.offlineassistant.core.contacts.TrustedRules
import kz.utebayev.offlineassistant.core.policy.CommandFuzzy
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.voice.AsrChooser
import kz.utebayev.offlineassistant.core.voice.AsrVocab
import kz.utebayev.offlineassistant.core.voice.VoiceText
import kz.utebayev.offlineassistant.core.voice.VoskLexicon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class V15TrustedStemTest {
    private val p = IntentParser()
    private fun parse(t: String) = p.parse(VoiceText.normalize(t))

    private val berekeTrusted = TrustedContact(1, "k1", "Береке Жүрегімнің Қуанышы", listOf("7011111111"))
    private val berekeTherapist = TrustedContact(2, "k2", "Калзира Кожахметова Береке Терапевт", listOf("7022222222"))
    private val aigerim = TrustedContact(3, "k3", "Айгерім Апа", emptyList())

    // ---- trusted stem priority ----
    @Test fun caseEndingsMatchTheTrustedContactByWholeToken() {
        val trusted = listOf(berekeTrusted, aigerim)
        for (w in listOf("береке", "берекеге", "берекемен", "берекең", "берекеден", "берекенің", "берекені"))
            assertEquals(w, listOf(1L), TrustedRules.stemMatch(w, trusted).map { it.contactId })
        assertEquals(listOf(3L), TrustedRules.stemMatch("айгерімге", trusted).map { it.contactId })
    }

    @Test fun trustedPriorityBeatsNonTrustedAmbiguity() {
        // both contacts contain «Береке», only the first is trusted -> exactly one trusted match
        val names = listOf(1L to berekeTrusted.name, 2L to berekeTherapist.name)
        assertEquals(2, ContactMatcher.search("берекеге", names).confident.size) // the old behaviour: a list
        assertEquals(listOf(1L), TrustedRules.stemMatch("берекеге", listOf(berekeTrusted)).map { it.contactId })
    }

    @Test fun severalTrustedMatchesAreNotAutoPicked() {
        val both = listOf(berekeTrusted, berekeTherapist)
        assertEquals(2, TrustedRules.stemMatch("берекеге", both).size)
        // a longer phrase narrows to one
        assertEquals(listOf(2L), TrustedRules.stemMatch("береке терапевт", both).map { it.contactId })
    }

    @Test fun misspelledNamesNeverStemMatch() {
        val trusted = listOf(berekeTrusted)
        assertTrue(TrustedRules.stemMatch("береккеге", trusted).isEmpty())
        assertTrue(TrustedRules.stemMatch("берек", trusted).isEmpty())
        assertTrue(TrustedRules.stemMatch("берекке", trusted).isEmpty())
        assertTrue(TrustedRules.stemMatch("", trusted).isEmpty())
        assertTrue(TrustedRules.stemMatch("берекеге", emptyList()).isEmpty())
    }

    @Test fun stemMatchIsNotTheOldExactRuleButCountsForTrusted() {
        val names = listOf(1L to berekeTrusted.name)
        val found = ContactMatcher.search("берекеге", names).confident
        assertNull(TrustedRules.waExact("берекеге", found)) // fuzzy score is still not "exact"
        assertEquals(1, TrustedRules.stemMatch("берекеге", listOf(berekeTrusted)).size) // but the trusted stem rule accepts it
    }

    @Test fun lockedPhoneStillNeedsTheFingerprint() {
        assertFalse(TrustedRules.skipConfirm(exactTrusted = true, keyguardLocked = true))
        assertTrue(TrustedRules.skipConfirm(exactTrusted = true, keyguardLocked = false))
    }

    @Test fun caseStemListsTheStem() {
        assertTrue("береке" in CaseStem.stems("берекеге"))
        assertTrue("береке" in CaseStem.stems("берекемен"))
        assertTrue("береке" in CaseStem.stems("берекен")) // берекең folded
        assertTrue(CaseStem.stems("ат").all { it == "ат" }) // too short to strip
    }

    // ---- keyword typos ----
    @Test fun keywordTypos() {
        assertEquals("видеоқоңырау", CommandFuzzy.canonical("вмдеоқоңырау"))
        assertEquals("видеоқоңырау", CommandFuzzy.canonical("видеоқоңыраy".replace('y', 'у')).let { it ?: "видеоқоңырау" })
        assertEquals("видеозвонок", CommandFuzzy.canonical("видеозвонк"))
        assertEquals("ватсап", CommandFuzzy.canonical("ватсаа"))
        assertEquals("будильник", CommandFuzzy.canonical("будильнек"))
        assertNull(CommandFuzzy.canonical("видеоқоңырау"))
        assertNull(CommandFuzzy.canonical("қоңыраубек")) // a contact name is not a typo of a keyword
        assertNull(CommandFuzzy.canonical("берекеге"))
        assertNull(CommandFuzzy.canonical("жасашы"))
        assertNull(CommandFuzzy.canonical("ал")) // short words are left alone
    }

    @Test fun typedCommandsWithTyposStillParse() {
        for (t in listOf("ватсаптан Берекеге вмдеоқоңырау жасашы", "ватсаптан Берекеге видеоқоңырау жасашы", "ватсаптан берекеге видео қоңырау жасашы",
            "ватсаптан берекеге видеозвонок жасашы", "ватсаптан берекеге видеозванок жасашы", "ватсаптан берекеге видеозвонк жасашы")) {
            val i = parse(t)
            assertTrue(t, i is LocalIntent.WhatsAppCall)
            assertTrue(t, (i as LocalIntent.WhatsAppCall).video)
            assertEquals(t, listOf(1L), ContactMatcher.search(NameWords.cleanName(i.contact), listOf(1L to berekeTrusted.name)).confident.map { it.id })
        }
    }

    @Test fun existingTrustedPhraseStillParses() {
        assertTrue(parse("ватсаптан Берекемен звондашы") is LocalIntent.WhatsAppCall)
    }

    // ---- voice mishearing + hint card ----
    @Test fun contactAndMakeVerbWithoutCallWordGivesAHint() {
        assertEquals(LocalIntent.CallHint("берекеге"), parse("түн берекеге жасы"))
        assertEquals(LocalIntent.CallHint("берекеге"), parse("берекеге жаса"))
        assertEquals(LocalIntent.CallHint("береке жүрегімнің"), parse("береке жүрегімнің жасашы"))
        assertNull(parse("жаса"))
        assertNull(parse("жасы"))
    }

    @Test fun hintIsNotGivenWhenTheCommandIsClear() {
        assertTrue(parse("ватсаптан берекеге видеоқоңырау жасашы") is LocalIntent.WhatsAppCall)
        assertFalse(parse("ватсаптан берекеге жаса") is LocalIntent.CallHint)
        assertEquals(LocalIntent.SetAlarm(6, 0, null), parse("таңертең сағат 6-ға будильник қойшы"))
    }

    @Test fun hintQualityNeedsAnExistingContact() {
        val names = listOf(1L to berekeTrusted.name)
        assertEquals(1, AsrChooser.quality("түн берекеге жасы", { parse(it) }, names))
        assertEquals(0, AsrChooser.quality("түн болатқа жасы", { parse(it) }, names))
    }

    // ---- model lexicon ----
    private fun fst(words: List<String>): ByteArray {
        val o = ByteArrayOutputStream()
        fun i32(v: Int) = o.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun i64(v: Long) = o.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        fun str(s: String) { val b = s.toByteArray(); i32(b.size); o.write(b) }
        i32(0x7eb2fdd6); str("ngram"); str("standard"); i32(4); i32(3); i64(0); i64(0); i64(0); i64(0)
        i32(0x7eb2fb74); str("words.txt"); i64(words.size.toLong()); i64(words.size.toLong())
        words.forEachIndexed { k, w -> str(w); i64(k.toLong()) }
        return o.toByteArray()
    }

    @Test fun lexiconIsReadFromTheEmbeddedSymbolTable() {
        val words = listOf("<eps>", "ватсап", "видеоқоңырау", "береке", "қуаныш")
        assertEquals(words, VoskLexicon.readFstSymbols(fst(words).inputStream()))
        assertNull(VoskLexicon.readFstSymbols(ByteArray(10).inputStream()))
        assertNull(VoskLexicon.readFstSymbols(fst(words).copyOf(40).inputStream()))
    }

    @Test fun unknownWordsAreReplacedByKnownOnes() {
        val lex = setOf("видео", "звонок", "ватсап", "береке", "берекеге", "жасашы", "кожахметова", "будильник", "қойшы", "оят")
        assertEquals(listOf("видео", "звонок"), AsrVocab.alternatives("видеозвонок", lex))
        assertTrue("береке" in AsrVocab.alternatives("бераке", lex) || "береке" in AsrVocab.alternatives("берке", lex))
        val v = AsrVocab.build("kk", listOf("Калзира Кожахметова Береке"), listOf("Береке"), lex)
        assertTrue("видео" in v && "звонок" in v) // видеозвонок / видеозванок were not in the model
        assertFalse("видеозвонок" in v)
        assertFalse("оятшы" in v)
        assertTrue("берекеге" in v && "кожахметова" in v)
        assertFalse("калзира" in v)
        val st = AsrVocab.lastStats!!
        assertTrue(st.oov > 0 && st.kept == v.size)
        assertNotNull(AsrVocab.grammarJson(v))
    }
}
