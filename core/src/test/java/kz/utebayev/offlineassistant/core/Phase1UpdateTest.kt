package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.android.AppMatcher
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.DenyReason
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.Origin
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.security.ScamAlertFormat
import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamLevel
import kz.utebayev.offlineassistant.core.voice.BuiltinCorrections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Phase 1 tests for issues #1-#5. */
class Phase1UpdateTest {
    private val p = IntentParser()
    private val dl = BankingDenylist()
    private val router = CommandRouter(p, dl)

    private fun blocked(s: String) =
        router.handle(Input.Owner(s, Origin.OWNER_VOICE)) == RouteResult.Blocked(DenyReason.BANKING_APP)

    // ---------------------------------------------------------------- #1 BankingDenylist

    private val newPackages = listOf(
        "kz.kkb.homebank", "ffinbank.myfreedom", "kz.forte.bank", "kz.forte.myforte", "kz.jusan.pay",
        "kz.berekebank.mobile.app", "kz.sdk.hcsbk.otbasy_mobile", "kz.eubank.smartbank", "kz.home.capp",
        "kz.altyn.portalmobile", "kz.altyn.business", "kz.nurbank.app", "kz.rbk.individual", "com.zaman.bank",
        "kz.kmf.bankapp", "com.shinhan.finance", "kz.bcc.juniorbank", "kz.jysan.junior.app", "kz.jysan.business",
        "kz.bcchub.business", "kz.berekebank.business.app", "kz.bankffin.ib", "kz.bcc_invest", "kz.halykbank.hf",
        "kz.alataucity.jusaninvest", "global.tradernet.terminal", "com.tradernet.freedom24app", "kz.enpf.mobile",
        "com.maanavan.mb_kyrgyzstan", "kz.optimabank.optima24", "kg.optima.mobile.compose.efr.prod",
        "kg.demirbank.mobileib.v3", "kg.bta.mobilebank2", "kg.o.nurtelecom", "uz.kapitalbank.android",
        "uz.kapitalbank.mobile24", "uz.kapitalbank.kbonline", "uz.dida.payme", "air.com.ssdsoftwaresolutions.clickuz",
        "ge.space.app.uzbekistan", "uz.anormobile.retail", "com.hamkorbank.mobile", "uz.paymart.paymart_mobile",
        "tj.freedombank.app", "com.halyk.mobileapp", "by.alfabank.abm",
        "com.samsung.android.spay", "com.paypal.android.p2pmobile", "com.revolut.revolut", "com.revolut.junior",
        "com.revolut.business", "com.transferwise.android", "com.payoneer.android", "com.remitly.androidapp",
        "com.westernunion.android.mtapp", "com.moneybookers.skrillpayments", "com.moneybookers.skrillpayments.neteller",
        "com.squareup.cash", "com.venmo", "com.paysend.app", "ru.tsk.ftc.bender.qpay", "com.yandex.bank",
        "com.binance.dev", "com.coinbase.android", "com.wallet.crypto.trustapp",
    )

    private val originalPackages = listOf(
        "kz.kaspi.mobile", "kz.halyk.onlinebank", "kz.halykbank.mobile", "kz.homebank.mobile",
        "kz.freedom.bank", "kz.ffin.mobile", "kz.jusan.mobile", "kz.tsb.app24", "kz.forte.mobile",
        "kz.bcc.starbanking", "kz.bcc.mobile", "kz.bereke.mobile", "kz.otbasybank.mobile",
        "kz.eubank.mobile", "kz.homecredit.mycredit", "com.google.android.apps.walletnfcrel",
    )

    @Test fun newBankingPackagesAreDenied() {
        for (pkg in newPackages) {
            assertTrue("package not in KNOWN_PACKAGES: " + pkg, pkg in BankingDenylist.KNOWN_PACKAGES)
            assertTrue("not denied: " + pkg, dl.isDenied(pkg, null))
            assertTrue("not denied (upper case): " + pkg, dl.isDenied(pkg.uppercase(), "Some Label"))
        }
    }

    @Test fun originalDenylistEntriesAreKept() {
        for (pkg in originalPackages) assertTrue("removed: " + pkg, pkg in BankingDenylist.KNOWN_PACKAGES && dl.isDenied(pkg, null))
        for (kw in listOf("kaspi", "halyk", "homebank", "onlinebank", "freedom", "ffin", "jusan", "forte", "bcc.",
            "centercredit", "bereke", "otbasy", "eubank", "altynbank", "homecredit", "sber", "bank",
            "wallet", "payment", ".pay", "pay.", "finance", "invest", "broker", "crypto", "binance", "credit", "loan"))
            assertTrue("package keyword removed: " + kw, kw in BankingDenylist.PACKAGE_KEYWORDS)
        for (kw in listOf("kaspi", "каспи", "halyk", "халық", "халык", "homebank", "jusan", "джусан", "forte", "форте",
            "freedom", "фридом", "bcc", "цбк", "bereke", "береке", "otbasy", "отбасы", "bank", "банк",
            "wallet", "кошел", "әмиян", "pay", "төлем", "платеж", "оплат", "финанс", "қаржы",
            "invest", "инвест", "crypto", "крипт"))
            assertTrue("label keyword removed: " + kw, kw in BankingDenylist.LABEL_KEYWORDS)
        for (s in listOf("каспиді аш", "халық банкті аш", "каспи аш", "открой каспи")) assertTrue(s, blocked(s))
    }

    @Test fun spokenBrandAliasesAreDeniedInQueries() {
        for (q in listOf("револют", "револютты", "револут", "revolut", "вайс", "вайсты", "вайсқа", "wise", "wise-ты",
            "клик", "кликті", "click", "пейми", "payme", "пейпал", "paypal", "пайонир", "ремитли", "вестерн юнион",
            "скрил", "венмо", "пейсенд", "оптима24", "демирбанк", "хамкор", "анорбанк", "нурбанк", "алтын банк",
            "коинбейс", "самсунг пей", "google pay", "трейдернет", "хазна"))
            assertTrue("query not denied: " + q, dl.matchesQuery(q))
    }

    @Test fun wiseAndClickOnlyMatchAsWholeWords() {
        for (q in listOf("clockwise", "otherwise", "likewise", "wiseguy", "clickhouse", "кликай", "doubleclick"))
            assertFalse("false positive: " + q, dl.matchesQuery(q))
        for (q in listOf("wise", "wise аш", "open wise", "click", "клик аш", "открой click"))
            assertTrue("whole word not denied: " + q, dl.matchesQuery(q))
        // labels: whole word only
        assertTrue(dl.isDenied("com.example.foo", "Wise"))
        assertTrue(dl.isDenied("com.example.foo", "Click Super App"))
        assertFalse(dl.isDenied("com.example.foo", "Clockwise"))
        assertFalse(dl.isDenied("com.example.notes", "Notes"))
    }

    @Test fun brandAliasesAreDeniedAsLabelsEvenWithUnknownPackage() {
        for (l in listOf("Revolut", "Револют", "PayPal", "Venmo", "Payoneer", "Western Union", "Payme", "Coinbase", "Altyn-i"))
            assertTrue("label not denied: " + l, dl.isDenied("com.example.unknown", l))
    }

    @Test fun voiceCommandsToOpenBankingAppsAreBlockedAtQueryCheck() {
        for (s in listOf("револют аш", "revolut аш", "открой револют", "револютты аш", "wise аш", "вайсты аш", "открой вайс",
            "клик аш", "click аш", "пейми аш", "пейпалды аш", "каспиді аш"))
            assertTrue("banking open not blocked: " + s + " -> " + router.handle(Input.Owner(s, Origin.OWNER_VOICE)), blocked(s))
        // normal apps still open
        for (s in listOf("ватсапты аш", "телеграмды аш", "ютубты аш"))
            assertTrue(s, router.handle(Input.Owner(s, Origin.OWNER_VOICE)) is RouteResult.Execute)
    }

    // ---------------------------------------------------------------- #2 ScamDetector

    private fun lvl(s: String) = ScamDetector.analyze(s).level
    private fun flagged(s: String) = lvl(s) != ScamLevel.NONE

    @Test fun newScamPatternsAreDetectedKkRuEn() {
        val scams = listOf(
            "Сәлемдемеңіз кеденде ұсталып тұр. Жеткізу ақысын төлеңіз: kz-post.xyz/",
            "Сәлемдемеңіздің мекенжайы қате көрсетілген, жаңартыңыз",
            "Ваша посылка задержана на таможне, оплатите пошлину: pochta-kz.top/",
            "Отправление: не удалось доставить, адрес указан неверно",
            "Your parcel is on hold at customs. Pay the delivery fee: usps-fee.com/",
            "Delivery failed: address is incomplete",
            "Сізде салық берешегі бар, бүгін төлеңіз",
            "Айыппұлды төлемесеңіз, өсімпұл есептеледі",
            "У вас задолженность по налогам, оплатите до завтра",
            "Штраф необходимо оплатить до конца недели",
            "You have an unpaid tax fine, pay now",
            "eGov: сіздің аккаунтыңыз бұғатталады, растау кодын енгізіңіз",
            "Ваш аккаунт будет заблокирован. Подтвердите личность по ссылке",
            "Ваш номер будет отключен, подтвердите данные",
            "Your account will be suspended. Confirm your identity",
            "Your number has been deactivated",
        )
        for (s in scams) assertTrue("scam missed: " + s + " -> " + ScamDetector.analyze(s), flagged(s))
    }

    @Test fun benignMessagesAreNotFlagged() {
        val benign = listOf(
            "Айыппұл төленді, рахмет",
            "Ваш штраф оплачен, спасибо",
            "Сәлемдемеңіз жеткізілді",
            "Посылка доставлена в пункт выдачи",
            "Your package was delivered",
            "Салық декларациясын тапсырдыңыз",
            "Бонусы начислены за покупку",
            "Мама, сегодня приду поздно",
            "Сәлем, кешке кездесеміз бе?",
            "Kaspi: покупка 5000 тг, магазин Small",
            "Ертең сағат 10-да кездесейік",
            "Доставка пиццы будет через 30 минут",
        )
        for (s in benign) assertEquals("false positive: " + s + " -> " + ScamDetector.analyze(s), ScamLevel.NONE, lvl(s))
    }

    @Test fun otpPinCvvAndCardNumbersStayMasked() {
        val secrets = listOf(
            "Код подтверждения: 482913. Никому не сообщайте." to "482913",
            "Растау коды: 7391." to "7391",
            "Your verification code is 55201" to "55201",
            "PIN: 4417" to "4417",
            "CVV 123" to "123",
            "Ваша посылка задержана на таможне. Код 5521" to "5521",
        )
        for ((sms, secret) in secrets) {
            val r = ScamAlertFormat.redactSecrets(sms)
            assertFalse(sms + " -> " + r, r.contains(secret))
            assertTrue(sms + " -> " + r, r.contains(ScamAlertFormat.MASK))
        }
        for (sms in listOf("Карта 4400 4301 2345 6789 заблокирована", "card 4400430123456789 blocked")) {
            val r = ScamAlertFormat.redactSecrets(sms)
            assertTrue(sms + " -> " + r, r.contains(ScamAlertFormat.CARD_MASK))
            assertFalse(r.contains("6789"))
        }
    }

    // ---------------------------------------------------------------- #3 AppMatcher

    private val apps = listOf(
        AppMatcher.App("com.whatsapp", "WhatsApp"),
        AppMatcher.App("org.telegram.messenger", "Telegram"),
        AppMatcher.App("com.google.android.youtube", "YouTube"),
        AppMatcher.App("com.instagram.android", "Instagram"),
        AppMatcher.App("com.miui.gallery", "Галерея"),
        AppMatcher.App("com.android.chrome", "Chrome"),
        AppMatcher.App("kz.kaspi.mobile", "Kaspi.kz"),
        AppMatcher.App("com.revolut.revolut", "Revolut"),
        AppMatcher.App("com.transferwise.android", "Wise"),
    )

    private fun resolved(sentence: String): AppMatcher.App? {
        val q = (p.parse(sentence) as? LocalIntent.OpenApp)?.query ?: sentence
        return AppMatcher.match(q, apps)
    }

    @Test fun russianCaseFormsResolveToNonBankingApps() {
        val expect = mapOf(
            "открой телегу" to "org.telegram.messenger", "зайди в телегу" to "org.telegram.messenger",
            "телегу открой" to "org.telegram.messenger", "инсту открой" to "com.instagram.android",
            "открой инсту" to "com.instagram.android", "галерею открой" to "com.miui.gallery",
            "открой вотсапп" to "com.whatsapp", "вотсапп аш" to "com.whatsapp",
        )
        for ((s, pkg) in expect) assertEquals(s + " parsed=" + p.parse(s), pkg, resolved(s)?.pkg)
        for ((q, pkg) in mapOf("телегу" to "org.telegram.messenger", "телеге" to "org.telegram.messenger",
            "телегой" to "org.telegram.messenger", "инсту" to "com.instagram.android", "инсте" to "com.instagram.android",
            "галерею" to "com.miui.gallery", "вотсапп" to "com.whatsapp"))
            assertEquals(q, pkg, AppMatcher.match(q, apps)?.pkg)
    }

    @Test fun noAliasEverResolvesToABankingApp() {
        val banks = listOf(
            AppMatcher.App("kz.kaspi.mobile", "Kaspi.kz"), AppMatcher.App("kz.halyk.onlinebank", "Halyk Homebank"),
            AppMatcher.App("com.revolut.revolut", "Revolut"), AppMatcher.App("com.transferwise.android", "Wise"),
            AppMatcher.App("air.com.ssdsoftwaresolutions.clickuz", "Click"), AppMatcher.App("uz.dida.payme", "Payme"),
            AppMatcher.App("com.paypal.android.p2pmobile", "PayPal"),
        )
        val nonBanking = apps.filter { !dl.isDenied(it.pkg, it.label) } + listOf(
            AppMatcher.App("com.android.deskclock", "Сағат"), AppMatcher.App("com.google.android.deskclock", "Clock"),
        )
        for (a in AppMatcher.ALIASES) {
            for (pkg in a.packages) assertFalse("alias package is banking: " + pkg, dl.isDenied(pkg, null))
            for (n in a.names) {
                assertFalse("alias name looks banking: " + n, dl.matchesQuery(n))
                val m = AppMatcher.match(n, banks)
                if (m != null) assertTrue("alias '" + n + "' resolved to banking app " + m + " without being denied", dl.isDenied(m.pkg, m.label))
                // With the real non-banking apps installed too, the alias must pick the non-banking one.
                val m2 = AppMatcher.match(n, nonBanking + banks)
                if (m2 != null) assertFalse("alias '" + n + "' resolved to banking app " + m2, dl.isDenied(m2.pkg, m2.label))
            }
        }
    }

    @Test fun bankingNamesResolvedByMatcherAreStillDenied() {
        for (q in listOf("револют", "wise", "каспи", "kaspi")) {
            val m = AppMatcher.match(q, apps)
            if (m != null) assertTrue(q + " -> " + m, dl.isDenied(m.pkg, m.label))
            assertTrue(q, dl.matchesQuery(q))
        }
    }

    // ---------------------------------------------------------------- #4 BuiltinCorrections

    @Test fun builtinCorrectionsFixCommandWords() {
        val expect = mapOf(
            "хабарламаларды окы" to "хабарламаларды оқы", "оки" to "оқы",
            "сонгы хабарламаларды окы" to "соңғы хабарламаларды оқы",
            "коныраулар тізімі" to "қоңыраулар тізімі", "кто званил" to "кто звонил",
            "прачитай сообщения" to "прочитай сообщения", "ким звонил" to "кім звонил", "кым хабарласты" to "кім хабарласты",
        )
        for ((a, b) in expect) assertEquals(a, b, BuiltinCorrections.apply(a))
        assertEquals(LocalIntent.ListMessages, p.parse("хабарламаларды окы"))
        assertEquals(LocalIntent.ListCalls, p.parse("ким звонил"))
        assertEquals(LocalIntent.ListCalls, p.parse("коныраулар тізімі"))
        assertEquals(LocalIntent.ListMessages, p.parse("прачитай сообщения"))
    }

    @Test fun correctionsKeepNegationAndContactNames() {
        assertEquals("хабарламаларды оқыма", BuiltinCorrections.apply("хабарламаларды окыма"))
        assertEquals(LocalIntent.SetAnnounce(false), p.parse("хабарламаларды окыма"))
        assertEquals(LocalIntent.SetAnnounce(false), p.parse("ватсаптан сообщение окыма"))
        assertEquals("оқыма", BuiltinCorrections.apply("окима"))
        // contact name «Ким» and Russian «кем» are untouched
        for (s in listOf("Ким", "Кимге хабарлама жаз", "Кимге қоңырау шал", "позвони Ким", "с кем ты говорил"))
            assertEquals(s, s, BuiltinCorrections.apply(s))
        assertNotEquals(LocalIntent.ListCalls, p.parse("Кимге хабарлама жаз"))
        // unrelated text unchanged
        assertEquals("сәлем қалайсың", BuiltinCorrections.apply("сәлем қалайсың"))
    }

    // ---------------------------------------------------------------- #5 string parity

    private fun resDir(): File = listOf(File("src/main/res"), File("core/src/main/res")).first { it.isDirectory }

    private fun strings(locale: String): Map<String, String> {
        val f = File(resDir(), locale + "/strings.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
        val nodes = doc.getElementsByTagName("string")
        val m = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as org.w3c.dom.Element
            m[e.getAttribute("name")] = e.textContent
        }
        return m
    }

    private fun placeholders(s: String) = Regex("%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z]").findAll(s.replace("%%", "")).map { it.value.replace(Regex("\\d+\\$"), "") }.toList().sorted()

    @Test fun kkRuEnStringKeysAndPlaceholdersMatch() {
        val kk = strings("values"); val ru = strings("values-ru"); val en = strings("values-en")
        assertTrue(kk.size > 300)
        assertEquals("ru missing: " + (kk.keys - ru.keys) + " extra: " + (ru.keys - kk.keys), kk.keys, ru.keys)
        assertEquals("en missing: " + (kk.keys - en.keys) + " extra: " + (en.keys - kk.keys), kk.keys, en.keys)
        for (k in kk.keys) {
            assertEquals("ru placeholder mismatch: " + k, placeholders(kk[k]!!), placeholders(ru[k]!!))
            assertEquals("en placeholder mismatch: " + k, placeholders(kk[k]!!), placeholders(en[k]!!))
            assertTrue("empty ru: " + k, ru[k]!!.isNotBlank())
            assertTrue("empty en: " + k, en[k]!!.isNotBlank())
        }
        assertTrue(kk["wa_a11y_calling"]!!.contains("%1\$s"))
    }
}
