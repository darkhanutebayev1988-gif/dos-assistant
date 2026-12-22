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
        return false
    }

    /** For a typed query like "Kaspi аш" before we even look up the app. */
    fun matchesQuery(query: String): Boolean {
        val q = query.lowercase()
        return isDenied(null, q) || extra.any { q.contains(it) }
    }

    companion object {
        /** Best-known package ids; keyword heuristics below cover variants and unknown banks. */
        val KNOWN_PACKAGES = setOf(
            "kz.kaspi.mobile", "kz.halyk.onlinebank", "kz.halykbank.mobile", "kz.homebank.mobile",
            "kz.freedom.bank", "kz.ffin.mobile", "kz.jusan.mobile", "kz.tsb.app24", "kz.forte.mobile",
            "kz.bcc.starbanking", "kz.bcc.mobile", "kz.bereke.mobile", "kz.otbasybank.mobile",
            "kz.eubank.mobile", "kz.homecredit.mycredit", "com.google.android.apps.walletnfcrel",
        )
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
        val DEFAULT_BRANDS = "Kaspi, Halyk/Homebank, Freedom, Jusan, Forte, BCC, Bereke, Otbasy, Eurasian, Home Credit"
    }
}
