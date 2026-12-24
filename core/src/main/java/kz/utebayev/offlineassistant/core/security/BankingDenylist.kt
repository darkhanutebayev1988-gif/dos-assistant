package kz.utebayev.offlineassistant.core.security

/** Banking and payment apps are off-limits by default: the assistant will not open or control them. */
class BankingDenylist(extraPackages: Collection<String> = emptyList()) {
    val extra: Set<String> = extraPackages.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    fun isDenied(packageName: String?, label: String?): Boolean {
        val pkg = packageName?.lowercase().orEmpty()
        val lbl = label?.lowercase().orEmpty()
        if (pkg.isNotEmpty()) {
            if (pkg in KNOWN_PACKAGES || pkg in extra) return true
            if (PACKAGE_KEYWORDS.any { pkg.contains(it) }) return true
        }
        if (lbl.isNotEmpty() && LABEL_KEYWORDS.any { lbl.contains(it) }) return true
        if (pkg.isNotEmpty() && EXTRA_PACKAGE_KEYWORDS.any { pkg.contains(it) }) return true
        if (lbl.isNotEmpty() && BRAND_ALIASES.any { lbl.contains(it) }) return true
        // Generic-looking brand names as a label: whole label or a whole word of it ("Wise", "Click Super App").
        if (lbl.isNotEmpty() && lbl.split(Regex("[^\\p{L}\\p{N}]+")).any { it in LABEL_WORDS }) return true
        return false
    }

    /** For a typed query like "Kaspi аш" before we even look up the app. */
    fun matchesQuery(query: String): Boolean {
        val q = query.lowercase().replace('ё', 'е')
        if (isDenied(null, q) || extra.any { q.contains(it) }) return true
        if (BRAND_ALIASES.any { q.contains(it) }) return true
        val words = q.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        // whole word, or the word with a Kazakh/Russian case ending («вайсқа», «кликті», «wise-ты»)
        return words.any { w -> QUERY_WORDS.any { b -> w == b || (w.startsWith(b) && w.removePrefix(b) in CASE_ENDINGS) } } ||
            KNOWN_PACKAGES.any { it in words } || extra.any { it in words }
    }

    companion object {
        /** Best-known package ids; keyword heuristics below cover variants and unknown banks. */
        val KNOWN_PACKAGES = setOf(
            "kz.kaspi.mobile", "kz.halyk.onlinebank", "kz.halykbank.mobile", "kz.homebank.mobile",
            "kz.freedom.bank", "kz.ffin.mobile", "kz.jusan.mobile", "kz.tsb.app24", "kz.forte.mobile",
            "kz.bcc.starbanking", "kz.bcc.mobile", "kz.bereke.mobile", "kz.otbasybank.mobile",
            "kz.eubank.mobile", "kz.homecredit.mycredit", "com.google.android.apps.walletnfcrel",
            // Phase 1 (#1): package ids checked against the Google Play listing on 2026-12-24 (see PR).
            // Kazakhstan
            "kz.kkb.homebank", "ffinbank.myfreedom", "kz.forte.bank", "kz.forte.myforte", "kz.jusan.pay",
            "kz.berekebank.mobile.app", "kz.sdk.hcsbk.otbasy_mobile", "kz.eubank.smartbank", "kz.home.capp",
            "kz.altyn.portalmobile", "kz.altyn.business", "kz.nurbank.app", "kz.rbk.individual", "com.zaman.bank",
            "kz.kmf.bankapp", "com.shinhan.finance", "kz.bcc.juniorbank", "kz.jysan.junior.app", "kz.jysan.business",
            "kz.bcchub.business", "kz.berekebank.business.app", "kz.bankffin.ib", "kz.bcc_invest", "kz.halykbank.hf",
            "kz.alataucity.jusaninvest", "global.tradernet.terminal", "com.tradernet.freedom24app", "kz.enpf.mobile",
            // Central Asia / CIS
            "com.maanavan.mb_kyrgyzstan", "kz.optimabank.optima24", "kg.optima.mobile.compose.efr.prod",
            "kg.demirbank.mobileib.v3", "kg.bta.mobilebank2", "kg.o.nurtelecom", "uz.kapitalbank.android",
            "uz.kapitalbank.mobile24", "uz.kapitalbank.kbonline", "uz.dida.payme", "air.com.ssdsoftwaresolutions.clickuz",
            "ge.space.app.uzbekistan", "uz.anormobile.retail", "com.hamkorbank.mobile", "uz.paymart.paymart_mobile",
            "tj.freedombank.app", "com.halyk.mobileapp", "by.alfabank.abm",
            // International payments / wallets / brokers
            "com.samsung.android.spay", "com.paypal.android.p2pmobile", "com.revolut.revolut", "com.revolut.junior",
            "com.revolut.business", "com.transferwise.android", "com.payoneer.android", "com.remitly.androidapp",
            "com.westernunion.android.mtapp", "com.moneybookers.skrillpayments", "com.moneybookers.skrillpayments.neteller",
            "com.squareup.cash", "com.venmo", "com.paysend.app", "ru.tsk.ftc.bender.qpay", "com.yandex.bank",
            "com.binance.dev", "com.coinbase.android", "com.wallet.crypto.trustapp",
        )
        /**
         * Spoken / localized brand names that the label keywords above do not cover (e.g. «револютты аш», «открой вайс»).
         * Only distinctive names: generic words ("wise", "click", "space") are matched as whole words in [QUERY_WORDS].
         */
        val BRAND_ALIASES = listOf(
            "revolut", "револют", "револут", "вайс",
            "payoneer", "пайонир", "пейонир", "remitly", "ремитли", "western union", "вестерн юнион", "вестерн",
            "skrill", "скрил", "neteller", "нетелер", "venmo", "венмо", "paysend", "пейсенд",
            "payme", "пейми", "пайми", "xazna", "хазна",
            "altyn", "алтын банк", "optima24", "оптима24", "demirbank", "демирбанк",
            "bakai", "бакай", "hamkor", "хамкор", "anorbank", "анорбанк", "kapitalbank", "капиталбанк",
            "nurbank", "нурбанк", "zaman bank", "заман банк", "kmf bank",
            "coinbase", "коинбейс", "койнбейс", "paypal", "пейпал", "пайпал",
            "samsung pay", "самсунг пей", "google pay", "гугл пей", "yandex pay", "яндекс пей",
            "freedom broker", "фридом брокер", "tradernet", "трейдернет",
        )
        /** Generic-looking brand names matched only as a whole word of the query («wise аш», «клик аш»). */
        val QUERY_WORDS = setOf(
            "wise", "click", "клик", "revolut", "револют", "револут", "payme", "xazna", "venmo",
        )
        /** Generic-looking brand names that deny an app when they appear as a whole word of its label. */
        val LABEL_WORDS = setOf("wise", "click", "клик")
        /** Kazakh / Russian case endings allowed after a [QUERY_WORDS] brand in a spoken query. */
        val CASE_ENDINGS = setOf(
            "ты", "ті", "ды", "ді", "ны", "ні", "қа", "ке", "ға", "ге", "та", "те", "да", "де", "тың", "тің", "дың", "дің",
            "ның", "нің", "тан", "тен", "дан", "ден", "нан", "нен", "мен", "бен", "пен", "ы", "і", "н",
            "а", "у", "е", "ом", "ой", "ым",
        )
        /** Package-name fragments of payment apps whose names contain no generic banking keyword. */
        val EXTRA_PACKAGE_KEYWORDS = listOf("revolut", "transferwise", "remitly", "westernunion", "clickuz", "skrillpayments")
        val PACKAGE_KEYWORDS = listOf(
            "kaspi", "halyk", "homebank", "onlinebank", "freedom", "ffin", "jusan", "forte", "bcc.",
            "centercredit", "bereke", "otbasy", "eubank", "altynbank", "homecredit", "sber", "bank",
            "wallet", "payment", ".pay", "pay.", "finance", "invest", "broker", "crypto", "binance", "credit", "loan",
        )
        val LABEL_KEYWORDS = listOf(
            "kaspi", "каспи", "halyk", "халық", "халык", "homebank", "jusan", "джусан", "forte", "форте",
            "freedom", "фридом", "bcc", "цбк", "bereke", "береке", "otbasy", "отбасы", "bank", "банк",
            "wallet", "кошел", "әмиян", "pay", "төлем", "платеж", "оплат", "финанс", "қаржы",
            "invest", "инвест", "crypto", "крипт",
        )
        val DEFAULT_BRANDS = "Kaspi, Halyk/Homebank, Freedom, Jusan/Alatau City, Forte, BCC, Bereke, Otbasy, Eurasian, Home Credit, " +
            "Altyn, Nurbank, RBK, MBANK, Uzum, Payme, Click, PayPal, Revolut, Wise, Google/Samsung Wallet"
    }
}
