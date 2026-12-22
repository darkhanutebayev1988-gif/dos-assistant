package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.identity.AssistantNames
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.stage4.GrantDecision
import kz.utebayev.offlineassistant.core.stage4.GrantKind
import kz.utebayev.offlineassistant.core.stage4.StandingGrants
import kz.utebayev.offlineassistant.core.voice.ModelCatalog
import kz.utebayev.offlineassistant.core.voice.ModelInstaller
import kz.utebayev.offlineassistant.core.voice.ModelRejected
import kz.utebayev.offlineassistant.core.voice.SpeechModel
import kz.utebayev.offlineassistant.core.voice.VoiceLanguage
import kz.utebayev.offlineassistant.core.voice.VoiceText
import kz.utebayev.offlineassistant.core.voice.VoskJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VoiceStage2Test {
    private fun zip(entries: Map<String, String>): ByteArray {
        val bo = ByteArrayOutputStream()
        ZipOutputStream(bo).use { z -> for ((n, c) in entries) { z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
        return bo.toByteArray()
    }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun tmp(): File = Files.createTempDirectory("vt").toFile()

    @Test fun catalogIsPinned() {
        assertEquals(listOf("kk", "ru", "en"), ModelCatalog.all.map { it.id })
        ModelCatalog.all.forEach { assertTrue(it.sha256.matches(Regex("[0-9a-f]{64}"))); assertTrue(it.bytes in 30_000_000..80_000_000) }
    }

    @Test fun installerAcceptsMatchingHashAndRejectsOthers() {
        val bytes = zip(mapOf("m1/am/final.mdl" to "x", "m1/conf/model.conf" to "y"))
        val m = SpeechModel("t", "m1", sha(bytes), bytes.size.toLong())
        val root = tmp()
        val inst = ModelInstaller(root, tmp())
        inst.install(ByteArrayInputStream(bytes), m)
        assertTrue(inst.isInstalled(m))
        assertEquals("x", File(inst.modelPath(m), "am/final.mdl").readText())
        val bad = SpeechModel("t2", "m1", "0".repeat(64), bytes.size.toLong())
        try { inst.install(ByteArrayInputStream(bytes), bad); fail() } catch (e: ModelRejected) { assertEquals("sha_mismatch", e.message) }
        assertFalse(inst.isInstalled(bad))
        // Manual import of an unknown file (not a catalog hash) is rejected.
        try { inst.install(ByteArrayInputStream(bytes), null); fail() } catch (e: ModelRejected) { assertEquals("sha_mismatch", e.message) }
    }

    @Test fun zipSlipIsRejected() {
        assertNull(ModelInstaller.safeEntryPath("../evil", "m1"))
        assertNull(ModelInstaller.safeEntryPath("m1/../../evil", "m1"))
        assertNull(ModelInstaller.safeEntryPath("/abs/x", "m1"))
        assertNull(ModelInstaller.safeEntryPath("other/x", "m1"))
        assertEquals("m1/a/b", ModelInstaller.safeEntryPath("m1/a/b", "m1"))
        val bytes = zip(mapOf("m1/ok" to "1", "m1/../../escape" to "2"))
        val m = SpeechModel("t", "m1", sha(bytes), bytes.size.toLong())
        val root = tmp()
        try { ModelInstaller(root, tmp()).install(ByteArrayInputStream(bytes), m); fail() } catch (e: ModelRejected) { assertEquals("unsafe_entry", e.message) }
        assertFalse(File(root.parentFile, "escape").exists())
    }

    @Test fun voskJson() {
        assertEquals("оятқыш жеті", VoskJson.text("{\n  \"text\" : \"оятқыш жеті\"\n}"))
        assertEquals("сәлем", VoskJson.partial("{ \"partial\" : \"сәлем\" }"))
        assertEquals("", VoskJson.text("{ \"partial\" : \"x\" }"))
        assertEquals("a \"b\"", VoskJson.text("{\"text\": \"a \\\"b\\\"\"}"))
    }

    @Test fun voiceTextBecomesParsableCommands() {
        val words = AssistantNames.wakeWordsFor("Dos")
        assertTrue("дос" in words)
        val p = IntentParser()
        assertEquals(LocalIntent.SetAlarm(7, 0, null), p.parse(VoiceText.normalize("дос оятқыш жетіде", words)))
        assertEquals(LocalIntent.SetAlarm(8, 30, null), p.parse(VoiceText.normalize("будильник восемь тридцать")))
        assertEquals("оятқыш 6:45", VoiceText.normalize("оятқыш алты қырық бес"))
        assertEquals("еске сал 25 минуттан кейін су іш", VoiceText.normalize("еске сал жиырма бес минуттан кейін су іш"))
        assertEquals("онда барамын", VoiceText.normalize("онда барамын"))
        assertEquals("telegram аш", VoiceText.normalize("Dos, telegram аш", words))
    }

    @Test fun voiceUsesSameGateAsTyping() {
        val r = CommandRouter(IntentParser(), BankingDenylist())
        // Spoken SMS still needs biometric, exactly like typed.
        val typed = r.handle(Input.Owner("смс +77011234567 сәлем", Origin.OWNER_TYPED))
        val voice = r.handle(Input.Owner("смс +77011234567 сәлем", Origin.OWNER_VOICE))
        assertTrue(voice is RouteResult.Execute && typed is RouteResult.Execute)
        voice as RouteResult.Execute; typed as RouteResult.Execute
        assertEquals(typed.intent, voice.intent)
        assertTrue(voice.needsBiometric && typed.needsBiometric)
        // Money by voice is refused like typed.
        assertTrue(r.handle(Input.Owner("Айгүлге 5000 теңге аудар", Origin.OWNER_VOICE)) is RouteResult.Blocked)
        // Spoken banking app open is still blocked.
        val bank = r.handle(Input.Owner("kaspi аш", Origin.OWNER_VOICE))
        assertTrue(bank is RouteResult.Blocked)
    }

    @Test fun ttsFallsBackToRussian() {
        val onlyRu: (Locale) -> Int = { if (it.language == "ru") 0 else -2 }
        val c = VoiceLanguage.choose(VoiceLanguage.KAZAKH, onlyRu)
        assertEquals("ru", c.locale?.language); assertTrue(c.fellBackToRussian)
        val kk = VoiceLanguage.choose(VoiceLanguage.KAZAKH) { 1 }
        assertEquals("kk", kk.locale?.language); assertFalse(kk.fellBackToRussian)
        assertNull(VoiceLanguage.choose(VoiceLanguage.KAZAKH) { -2 }.locale)
        assertEquals("сәлем көру", VoiceLanguage.speakable("**сәлем** https://x.y/z көру"))
    }

    @Test fun stage4GrantsNeverCoverMoneyCodesOrBanking() {
        val g = StandingGrants()
        assertEquals(GrantDecision.AskOwner, g.decide(GrantKind.DICTATED_REPLY, "Айгүл", 0, false, false))
        g.grant(GrantKind.DICTATED_REPLY, "Айгүл", 0)
        assertEquals(GrantDecision.Allowed(false), g.decide(GrantKind.DICTATED_REPLY, " айгүл ", 1, false, false))
        assertTrue(g.decide(GrantKind.DICTATED_REPLY, "Айгүл", 1, true, false) is GrantDecision.Refused)
        assertTrue(g.decide(GrantKind.ANNOUNCE_SENDER, "Айгүл", 1, false, true) is GrantDecision.Refused)
        g.grant(GrantKind.ONLINE_AI, "*", 0, ttlMs = 1000)
        assertEquals(GrantDecision.Allowed(false), g.decide(GrantKind.ONLINE_AI, "*", 999, false, false))
        assertEquals(GrantDecision.AskOwner, g.decide(GrantKind.ONLINE_AI, "*", 1000, false, false))
        g.revoke(GrantKind.DICTATED_REPLY, "АЙГҮЛ")
        assertEquals(GrantDecision.AskOwner, g.decide(GrantKind.DICTATED_REPLY, "Айгүл", 2, false, false))
    }
}
