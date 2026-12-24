package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.android.AppMatcher
import kz.utebayev.offlineassistant.core.android.BackgroundDecision
import kz.utebayev.offlineassistant.core.android.BackgroundEligibility
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.KazakhTime
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.voice.KazakhLetters
import kz.utebayev.offlineassistant.core.voice.KkHarmony
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 2: Kazakh letter restoration, Kazakh reminder/alarm phrases, harmonized dative endings, mixed kk/ru. */
class Phase2UpdateTest {
    private val p = IntentParser()
    private val dl = BankingDenylist()
    private val router = CommandRouter(p, dl)
    private val apps = listOf(
        AppMatcher.App("com.whatsapp", "WhatsApp"),
        AppMatcher.App("org.telegram.messenger", "Telegram"),
        AppMatcher.App("com.google.android.youtube", "YouTube"),
        AppMatcher.App("com.instagram.android", "Instagram"),
        AppMatcher.App("kz.kaspi.mobile", "Kaspi.kz"),
        AppMatcher.App("com.revolut.revolut", "Revolut"),
    )

    private fun openPkg(s: String): String? {
        val o = p.parse(s) as? LocalIntent.OpenApp ?: return null
        return AppMatcher.match(o.query, apps)?.pkg
    }

    // ---------- Kazakh letter restoration (command words only) ----------

    @Test fun restoresKazakhLettersInCommandWords() {
        val expect = mapOf(
            "сагат жетиде оят" to "сағат жетіде оят",
            "телеграмга кир" to "телеграмға кір",
            "телеграмга кирши" to "телеграмға кірші",
            "ертен сагат сегизде оят" to "ертең сағат сегізде оят",
            "тунги он екиде оят" to "түнгі он екіде оят",
            "жети кырык бесте оят" to "жеті қырық бесте оят",
            "жарым сагаттан кейін еске сал" to "жарым сағаттан кейін еске сал",
            "бир жарым сагаттан кейін еске сал" to "бір жарым сағаттан кейін еске сал",
            "сонгы коныраулар" to "соңғы қоңыраулар",
            "ватсапка кир" to "ватсапқа кір",
        )
        for ((heard, want) in expect) assertEquals(heard, want, KazakhLetters.apply(heard))
    }

    @Test fun restoredCommandsAreUnderstood() {
        assertEquals(LocalIntent.SetAlarm(7, 0, null), p.parse("сагат жетиде оят"))
        assertEquals(LocalIntent.ListCalls, p.parse("сонгы коныраулар"))
    }

    @Test fun restorationIsIdempotentAndLeavesCorrectTextAlone() {
        for (s in listOf("сағат жетіде оят", "телеграмға кір", "привет как дела", "open telegram", "маған кім қоңырау шалды"))
            assertEquals(s, s, KazakhLetters.apply(s))
        val once = KazakhLetters.apply("сагат жетиде оят")
        assertEquals(once, KazakhLetters.apply(once))
    }

    @Test fun contactNamesAreNeverAlteredByRestoration() {
        for (s in listOf(
            "Береке", "Гулназ", "Айгерим", "Кайрат", "Нурлан", "Жанибек", "Серик", "Асель", "Дархан", "Кир",
            "Берекеге конырау шал", "гулназга хабарлама жаз", "Айгеримге жаз", "Кайратка конырау шал",
        )) {
            val out = KazakhLetters.apply(s)
            val name = s.split(' ').first()
            assertEquals("name changed in: " + s + " -> " + out, name, out.split(' ').first())
        }
        // the whole phrase keeps the name, only the command word is restored
        assertEquals("Берекеге қоңырау шал", KazakhLetters.apply("Берекеге конырау шал"))
        assertEquals("гулназга хабарлама жаз", KazakhLetters.apply("гулназга хабарлама жаз"))
        // «кир» away from a dative app word is not touched (could be a name or another word)
        assertEquals("кир жу", KazakhLetters.apply("кир жу"))
        assertEquals("бир", KazakhLetters.apply("бир"))
    }

    @Test fun restorationKeepsNegation() {
        assertEquals("окима", KazakhLetters.apply("окима")) // і/ы not merged: unchanged, still negated
        assertEquals(LocalIntent.SetAnnounce(false), p.parse("окима"))
        assertEquals(LocalIntent.SetAnnounce(false), p.parse("ватсаптан сообщение окима"))
        assertNull(p.parse("телеграмга кирме"))
        assertNull(p.parse("ватсапка кирме"))
        assertNull(p.parse("сагат жетиде оятпа"))
        assertNull(p.parse("телеграмды ашпа"))
        assertNull(p.parse("бес минуттан кейін еске салма"))
        assertNull(p.parse("еске салма бес минуттан кейін"))
    }

    // ---------- «телеграмга кир» opens Telegram ----------

    @Test fun restoredKirPhraseOpensTelegram() {
        for (s in listOf("телеграмга кир", "телеграмга кирши", "телеграмга кір", "телеграмга кірші", "телеграмға кір", "ватсапка кир", "инстаграмга кир", "ютубка кир"))
            assertTrue("not OpenApp: " + s + " -> " + p.parse(s), p.parse(s) is LocalIntent.OpenApp)
        assertEquals("org.telegram.messenger", openPkg("телеграмга кир"))
        assertEquals("org.telegram.messenger", openPkg("телеграмга кирши"))
        assertEquals("org.telegram.messenger", openPkg("телеграмга кір"))
        assertEquals("org.telegram.messenger", openPkg("телеграмға кір"))
        assertEquals("com.whatsapp", openPkg("ватсапка кир"))
        assertEquals("com.instagram.android", openPkg("инстаграмга кир"))
        assertEquals("com.google.android.youtube", openPkg("ютубка кир"))
        val r = router.handle(Input.Owner("телеграмга кир", Origin.OWNER_VOICE))
        assertEquals(BackgroundDecision.RUN_HEADLESS, BackgroundEligibility.decide(r))
    }

    @Test fun negatedRestoredKirNeverOpens() {
        for (s in listOf("телеграмга кирме", "телеграмга кірме", "ватсапка кирме", "телеграмга кирмеңіз"))
            assertFalse("negation opened: " + s, p.parse(s) is LocalIntent.OpenApp)
    }

    // ---------- banking stays blocked for restored / fuzzy forms ----------

    @Test fun noRestoredOrFuzzyFormResolvesToBankingApp() {
        for (s in listOf(
            "каспиди аш", "каспиді аш", "каспиге кир", "каспиге кір", "каспийге кир", "каспи аш", "открой каспи",
            "револютты аш", "револют аш", "revolut аш", "халык банкті аш", "халыкка кир", "жусанга кир", "фридомга кир",
        )) {
            val intent = p.parse(s)
            if (intent is LocalIntent.OpenApp) {
                val r = router.handle(Input.Owner(s, Origin.OWNER_VOICE))
                assertEquals("banking not blocked: " + s + " -> " + r, BackgroundDecision.SPEAK_BLOCKED, BackgroundEligibility.decide(r))
                val resolved = AppMatcher.match(intent.query, apps)
                if (resolved != null && resolved.pkg in setOf("kz.kaspi.mobile", "com.revolut.revolut"))
                    assertTrue("resolved bank not denied: " + s, dl.isDenied(resolved.pkg, resolved.label) || dl.matchesQuery(intent.query))
            }
            // restoration itself never produces a bank name out of something else
            assertFalse(KazakhLetters.apply(s).contains("каспи") && !s.lowercase().contains("каспи"))
        }
        for (s in listOf("каспиди аш", "револютты аш", "каспиге кир")) {
            val r = router.handle(Input.Owner(s, Origin.OWNER_VOICE))
            assertEquals("banking not blocked: " + s + " -> " + r, BackgroundDecision.SPEAK_BLOCKED, BackgroundEligibility.decide(r))
        }
        assertTrue(dl.matchesQuery("каспиди"))
        assertTrue(dl.matchesQuery("револютты"))
    }

    @Test fun letterRestorationVocabularyHasNoBankNames() {
        for (bank in listOf("каспи", "kaspi", "халык", "halyk", "жусан", "jusan", "фридом", "freedom", "revolut", "револют", "forte", "bcc", "bereke bank", "altyn"))
            assertEquals(bank, bank, KazakhLetters.apply(bank))
    }

    // ---------- Kazakh reminders ----------

    @Test fun kazakhReminderDurations() {
        assertEquals(LocalIntent.Reminder(5, ""), p.parse("бес минуттан кейін еске сал"))
        assertEquals(LocalIntent.Reminder(5, "дәрі ішу"), p.parse("бес минуттан кейін еске сал дәрі ішу"))
        assertEquals(LocalIntent.Reminder(30, ""), p.parse("жарым сағаттан кейін еске сал"))
        assertEquals(LocalIntent.Reminder(30, ""), p.parse("жарым сагаттан кейін еске сал"))
        assertEquals(LocalIntent.Reminder(30, "дәрі ішу"), p.parse("жарым сағаттан кейін еске сал дәрі ішу"))
        assertEquals(LocalIntent.Reminder(90, ""), p.parse("бір жарым сағаттан кейін еске сал"))
        assertEquals(LocalIntent.Reminder(90, ""), p.parse("бир жарым сагаттан кейін еске сал"))
        assertEquals(LocalIntent.Reminder(10, ""), p.parse("через 10 минут напомни"))
        assertEquals(LocalIntent.Reminder(10, "позвонить"), p.parse("через 10 минут напомни позвонить"))
        assertEquals(LocalIntent.Reminder(5, ""), p.parse("еске сал бес минуттан кейін"))
    }

    @Test fun negatedKazakhRemindersAreNotReminders() {
        for (s in listOf("бес минуттан кейін еске салма", "жарым сағаттан кейін еске салма", "через 10 минут не напоминай"))
            assertFalse(s + " -> " + p.parse(s), p.parse(s) is LocalIntent.Reminder)
    }

    // ---------- Kazakh alarms ----------

    @Test fun kazakhAlarmPhrases() {
        assertEquals(LocalIntent.SetAlarm(8, 0, null), p.parse("ертең сағат сегізде оят"))
        assertEquals(LocalIntent.SetAlarm(8, 0, null), p.parse("ертен сагат сегизде оят"))
        assertEquals(LocalIntent.SetAlarm(0, 0, null), p.parse("түнгі он екіде оят"))
        assertEquals(LocalIntent.SetAlarm(0, 0, null), p.parse("тунги он екиде оят"))
        assertEquals(LocalIntent.SetAlarm(7, 45, null), p.parse("жеті қырық бесте оят"))
        assertEquals(LocalIntent.SetAlarm(7, 45, null), p.parse("жети кырык бесте оят"))
        assertEquals(LocalIntent.SetAlarm(7, 0, null), p.parse("сағат жетіде оят"))
    }

    @Test fun negatedKazakhAlarmsAreNotAlarms() {
        for (s in listOf("ертең сағат сегізде оятпа", "түнгі он екіде оятпа", "жеті қырық бесте оятпа"))
            assertFalse(s + " -> " + p.parse(s), p.parse(s) is LocalIntent.SetAlarm)
    }

    @Test fun dayMarkerStripping() {
        assertEquals("сағат 8-де оят", KazakhTime.stripDayMarker("ертең сағат 8-де оят"))
        assertNull(KazakhTime.stripDayMarker("сағат 8-де оят"))
        assertNull(KazakhTime.stripDayMarker("ертең"))
    }

    // ---------- mixed kk/ru ----------

    @Test fun mixedKazakhRussianUtterances() {
        assertEquals("org.telegram.messenger", openPkg("телеграмды открой"))
        assertEquals("org.telegram.messenger", openPkg("открой телеграм"))
        assertEquals(LocalIntent.Reminder(5, ""), p.parse("напомни бес минуттан кейін"))
        assertEquals(LocalIntent.Reminder(5, "дәрі ішу"), p.parse("напомни бес минуттан кейін дәрі ішу"))
        assertEquals(LocalIntent.Reminder(30, ""), p.parse("напомни жарым сағаттан кейін"))
        assertEquals(LocalIntent.Reminder(90, ""), p.parse("напомни бір жарым сағаттан кейін"))
        assertEquals(LocalIntent.Reminder(10, ""), p.parse("через 10 минут еске сал"))
        assertEquals(LocalIntent.Reminder(10, "дәрі ішу"), p.parse("через 10 минут еске сал дәрі ішу"))
        assertEquals(LocalIntent.Reminder(30, ""), p.parse("через полчаса еске сал"))
    }

    @Test fun mixedNegationsStayRejected() {
        assertNull(p.parse("через 10 минут еске салма"))
        assertFalse(p.parse("телеграмды открывать не надо") is LocalIntent.OpenApp)
    }

    // ---------- harmonized dative endings in replies ----------

    @Test fun dativeHarmonyForNames() {
        assertEquals("Береке-ге", KkHarmony.withDative("Береке"))
        assertEquals("Айжан-ға", KkHarmony.withDative("Айжан"))
        assertEquals("Дос-қа", KkHarmony.withDative("Дос"))
        assertEquals("Бақыт-қа", KkHarmony.withDative("Бақыт"))
        assertEquals("Гүлназ-ға", KkHarmony.withDative("Гүлназ"))
        assertEquals("Әсел-ге", KkHarmony.withDative("Әсел"))
    }

    @Test fun dativeHarmonyForClockTimesAndNumbers() {
        assertEquals("06:30-ға", KkHarmony.withDative("06:30"))
        assertEquals("07:00-ге", KkHarmony.withDative("07:00"))
        assertEquals("ке", KkHarmony.dative("5"))
        assertEquals("ға", KkHarmony.dative("6"))
    }

    @Test fun dativeOnlyAppliedInKazakhReplies() {
        assertEquals("Береке-ге", KkHarmony.dativeArg("kk", "Береке"))
        assertEquals("Береке", KkHarmony.dativeArg("ru", "Береке"))
        assertEquals("Береке", KkHarmony.dativeArg("en", "Береке"))
        assertEquals("06:30-ға", KkHarmony.dativeArg("kk", "06:30"))
        assertEquals("06:30", KkHarmony.dativeArg("ru", "06:30"))
    }
}
