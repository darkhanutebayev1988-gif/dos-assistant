package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.contacts.NameWords
import kz.utebayev.offlineassistant.core.contacts.TrustedContact
import kz.utebayev.offlineassistant.core.contacts.TrustedRules
import kz.utebayev.offlineassistant.core.policy.ActionDispatcher
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.DenyReason
import kz.utebayev.offlineassistant.core.policy.DispatchOutcome
import kz.utebayev.offlineassistant.core.policy.ExecResult
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.voice.AsrChooser
import kz.utebayev.offlineassistant.core.voice.AsrPipeline
import kz.utebayev.offlineassistant.core.voice.AsrVocab
import kz.utebayev.offlineassistant.core.voice.CorrectionEngine
import kz.utebayev.offlineassistant.core.voice.CorrectionPair
import kz.utebayev.offlineassistant.core.voice.EnergyVad
import kz.utebayev.offlineassistant.core.voice.SpeechEngines
import kz.utebayev.offlineassistant.core.voice.VoiceText
import kz.utebayev.offlineassistant.core.voice.WhisperPrompt
import kz.utebayev.offlineassistant.ipc.IpcContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V16CorrectionsTest {
    private val parser = IntentParser()
    private val names = listOf(1L to "Береке Жүрегімнің Қуанышы", 2L to "Самал Ахметова", 3L to "Айгерім")
    private val quality: (String) -> Int = { t -> AsrChooser.quality(t, { parser.parse(VoiceText.normalize(it)) }, names) }
    private val bereke = TrustedContact(1, "k1", "Береке Жүрегімнің Қуанышы", listOf("7011111111"))

    private val pair = CorrectionPair("түн берекеге жасы", "ватсаптан берекеге видеоқоңырау жасашы", 1L)

    @Test fun exactPairWins() {
        val r = CorrectionEngine.apply("Түн берекеге жасы", listOf(pair), quality)
        assertEquals("exact", r.how)
        assertEquals(pair.correct, r.text)
    }

    @Test fun nearPhraseIsCorrected() {
        val r = CorrectionEngine.apply("тун берекеге жасы", listOf(pair), quality)
        assertEquals("phrase", r.how)
        assertEquals(pair.correct, r.text)
        assertTrue(CorrectionEngine.phraseSim(CorrectionEngine.tokens("тун берекеге жасы"), CorrectionEngine.tokens(pair.heard)) >= 0.8)
    }

    @Test fun differentNameIsNeverANearPhrase() {
        val p = CorrectionPair("ватсаптан самалға видео қоңырау жасашы", "ватсаптан самалға видеоқоңырау жасашы")
        val sim = CorrectionEngine.phraseSim(CorrectionEngine.tokens("ватсаптан айгерімге видео қоңырау жасашы"), CorrectionEngine.tokens(p.heard))
        assertTrue("sim=" + sim, sim < CorrectionEngine.PHRASE_MIN)
        val r = CorrectionEngine.apply("ватсаптан айгерімге видео қоңырау жасашы", listOf(p)) { 0 }
        assertFalse(r.text.contains("самал"))
    }

    @Test fun strongCommandIsNotRewrittenByANearPhrase() {
        val p = CorrectionPair("берекеге қоңырау шалш", "самалға қоңырау шал")
        // "берекеге қоңырау шал" is already a valid command: only an exact saved phrase may replace it.
        val r = CorrectionEngine.apply("берекеге қоңырау шал", listOf(p)) { 2 }
        assertFalse(r.applied)
    }

    @Test fun wordRulesFromAlignedDiff() {
        val r1 = CorrectionEngine.wordRules(CorrectionPair("берекеге ванда жасы", "берекеге званда жаса"))
        assertTrue(r1.toString(), r1.contains(CorrectionEngine.WordRule(listOf("жасы"), listOf("жаса"))))
        assertTrue(r1.toString(), r1.contains(CorrectionEngine.WordRule(listOf("ванда"), listOf("званда"))))
        val r2 = CorrectionEngine.wordRules(CorrectionPair("берекеге видео қоңырау жаса", "берекеге видеоқоңырау жаса"))
        assertTrue(r2.toString(), r2.contains(CorrectionEngine.WordRule(listOf("видео", "қоңырау"), listOf("видеоқоңырау"))))
        val r3 = CorrectionEngine.wordRules(CorrectionPair("түн берекеге жаса", "берекеге жаса"))
        assertTrue(r3.toString(), r3.contains(CorrectionEngine.WordRule(listOf("түн"), emptyList())))
        // a different NAME is never a word rule
        val r4 = CorrectionEngine.wordRules(CorrectionPair("берекеге қоңырау шал", "самалға қоңырау шал"))
        assertTrue(r4.toString(), r4.none { it.from == listOf("берекеге") && it.to == listOf("самалға") })
    }

    @Test fun wordRulesOnlyWhenTheyMakeAValidCommand() {
        val pairs = listOf(CorrectionPair("берекеге ванда жасы", "берекеге званда жаса"))
        val q: (String) -> Int = { t -> if (t.contains("жаса") && !t.contains("жасы")) 2 else 0 }
        val r = CorrectionEngine.apply("айгерімге қоңырау жасы", pairs, q)
        assertEquals("words", r.how)
        assertEquals("айгерімге қоңырау жаса", r.text)
        // already valid: untouched
        val r2 = CorrectionEngine.apply("айгерімге қоңырау жасы", pairs) { 2 }
        assertFalse(r2.applied)
        // a rule that does not help is not used
        val r3 = CorrectionEngine.apply("айгерімге қоңырау жасы", pairs) { 0 }
        assertFalse(r3.applied)
    }

    @Test fun correctionCannotTurnIntoMoneyWithoutConfirmation() {
        val p = CorrectionPair("ақыш жібер берекеге", "Берекеге ақша аудар 5000 теңге")
        val r = CorrectionEngine.apply("ақыш жібер берекеге", listOf(p), quality)
        assertTrue(r.applied)
        assertTrue(parser.parse(r.text) is LocalIntent.MoneyRequest)
        val router = CommandRouter()
        for (origin in listOf(Origin.OWNER_VOICE, Origin.OWNER_TYPED)) {
            val route = router.handle(Input.Owner(r.text, origin))
            assertEquals(RouteResult.Blocked(DenyReason.MONEY_NOT_SUPPORTED), route)
            var called = false
            val out = ActionDispatcher { called = true; ExecResult(true, "") }.dispatch(route, biometricPassed = true)
            assertEquals(DispatchOutcome.Refused(DenyReason.MONEY_NOT_SUPPORTED), out)
            assertFalse(called)
        }
    }

    @Test fun correctedCallKeepsTheSameGate() {
        val p = CorrectionPair("сегіз жеті қоңыр шал", "87011234567 нөміріне қоңырау шал")
        val r = CorrectionEngine.apply("сегіз жеті қоңыр шал", listOf(p), quality)
        val router = CommandRouter()
        val viaDict = router.handle(Input.Owner(r.text, Origin.OWNER_VOICE))
        val typed = router.handle(Input.Owner("87011234567 нөміріне қоңырау шал", Origin.OWNER_TYPED))
        assertTrue(viaDict is RouteResult.Execute && typed is RouteResult.Execute)
        assertTrue((viaDict as RouteResult.Execute).needsBiometric) // a phone call still needs the fingerprint
        assertEquals((typed as RouteResult.Execute).needsBiometric, viaDict.needsBiometric)
        var called = false
        assertEquals(DispatchOutcome.NeedsBiometric, ActionDispatcher { called = true; ExecResult(true, "") }.dispatch(viaDict))
        assertFalse(called)
    }

    @Test fun trustedSkipStillNeedsStemOnFinalTextAndUnlockedPhone() {
        val r = CorrectionEngine.apply("түн берекеге жасы", listOf(pair), quality)
        val i = parser.parse(VoiceText.normalize(r.text))
        assertTrue(i.toString(), i is LocalIntent.WhatsAppCall && i.video)
        val stem = TrustedRules.stemMatch(NameWords.cleanName((i as LocalIntent.WhatsAppCall).contact), listOf(bereke))
        assertEquals(listOf(1L), stem.map { it.contactId })
        assertFalse(TrustedRules.skipConfirm(stem.size == 1, keyguardLocked = true))
        assertTrue(TrustedRules.skipConfirm(stem.size == 1, keyguardLocked = false))
        // a correction to a NON-trusted name gets no skip
        val r2 = CorrectionEngine.apply("түн самалға жасы", listOf(CorrectionPair("түн самалға жасы", "ватсаптан самалға видеоқоңырау жасашы")), quality)
        val i2 = parser.parse(VoiceText.normalize(r2.text)) as LocalIntent.WhatsAppCall
        assertTrue(TrustedRules.stemMatch(NameWords.cleanName(i2.contact), listOf(bereke)).isEmpty())
    }

    @Test fun jsonRoundTripAndImportSafety() {
        val list = listOf(CorrectionPair("сөз \"тырнақша\"", "жол\nекі \\ слеш", 5L), pair)
        val back = CorrectionEngine.fromJson(CorrectionEngine.toJson(list))
        assertEquals(list, back)
        val plain = CorrectionEngine.fromJson("[{\"heard\":\"а б\",\"correct\":\"в г\"},{\"heard\":\"x\",\"correct\":\"x\"},{\"heard\":1}]")
        assertEquals(listOf(CorrectionPair("а б", "в г", 0L)), plain)
        var threw = false
        try { CorrectionEngine.fromJson("{\"pairs\":[{\"heard\":") } catch (_: IllegalArgumentException) { threw = true }
        assertTrue(threw)
        val big = (1..800).joinToString(",", "[", "]") { "{\"heard\":\"h$it\",\"correct\":\"c$it\"}" }
        assertEquals(CorrectionEngine.MAX_PAIRS, CorrectionEngine.fromJson(big).size)
    }

    @Test fun correctWordsFeedVocabAndPrompt() {
        val words = CorrectionEngine.correctWords(listOf(pair, CorrectionPair("а", "сағат 7 калзира")))
        assertTrue(words.containsAll(listOf("ватсаптан", "видеоқоңырау", "калзира")))
        assertFalse(words.contains("7"))
        val lex = setOf("ватсаптан", "видеоқоңырау", "берекеге", "жасашы")
        val v = AsrVocab.build("kk", emptyList(), emptyList(), lex, listOf("калзира", "видеоқоңырау"))
        assertTrue(v.contains("видеоқоңырау"))
        assertFalse(v.contains("калзира")) // not in the model's lexicon: not added
        val prompt = WhisperPrompt.build("kk", listOf("Береке Жүрегімнің Қуанышы"), words)
        assertTrue(prompt, prompt.contains("Береке") && prompt.contains("калзира"))
        assertTrue(prompt.length <= WhisperPrompt.MAX_CHARS)
        val long = WhisperPrompt.build("kk", (1..100).map { "Аты$it Тегі" }, emptyList())
        assertTrue(long.length <= WhisperPrompt.MAX_CHARS)
    }

    @Test fun enginePickAndWhisperCatalog() {
        assertEquals("whisper", SpeechEngines.pick("auto", true, true, "kk"))
        assertEquals("vosk", SpeechEngines.pick("auto", false, true, "kk"))
        assertEquals("vosk", SpeechEngines.pick("whisper", true, false, "kk"))
        assertEquals("vosk", SpeechEngines.pick("whisper", true, true, "ru")) // the pinned model is Kazakh only
        assertEquals("vosk", SpeechEngines.pick("vosk", true, true, "kk"))
        assertTrue(IpcContract.isKnownModel(IpcContract.WHISPER_ID))
        assertTrue(IpcContract.urlFor("whisper").startsWith("https://huggingface.co/") && IpcContract.urlFor("whisper").contains("/resolve/2280f9115438b9d01394e939a8b18bfddd11bf71/"))
        assertEquals(81768602L, IpcContract.bytesFor("whisper"))
        assertEquals(64, IpcContract.shaFor("whisper").length)
        assertEquals(IpcContract.WHISPER_FILE, IpcContract.fileNameFor("whisper"))
        assertTrue(IpcContract.API_VERSION >= 4)
    }

    @Test fun whisperTextCleanupAndVad() {
        assertEquals("Берекеге видеоқоңырау жасашы", AsrPipeline.cleanWhisper(" Берекеге видеоқоңырау жасашы."))
        assertEquals("сағат 7:30 ға оят", AsrPipeline.cleanWhisper("«Сағат 7:30-ға оят!»".lowercase()).replace("-", " "))
        val vad = EnergyVad()
        val quiet = ShortArray(1600) { ((it % 7) - 3).toShort() }
        val loud = ShortArray(1600) { (if (it % 2 == 0) 6000 else -6000).toShort() }
        assertFalse(vad.isSpeech(quiet, quiet.size))
        assertFalse(vad.isSpeech(quiet, quiet.size))
        assertTrue(vad.isSpeech(loud, loud.size))
        assertNull(null)
    }
}
