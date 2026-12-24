package kz.utebayev.offlineassistant.core.security

import kz.utebayev.offlineassistant.core.util.rxI

enum class ScamLevel { NONE, SUSPICIOUS, HIGH }

data class ScamVerdict(val score: Int, val level: ScamLevel, val reasons: List<String>)

/** Local rule-based scam SMS detector (Kazakh + Russian + a little English). Works fully offline. */
object ScamDetector {
    private class Rule(val id: String, pattern: String, val weight: Int) { val regex = rxI(pattern) }

    private val rules = listOf(
        // Kazakh
        Rule("kk: кодты айтыңыз", "код(?:ты|ын|ыңызды|ды)?\\s+(?:айт|хабарла|жібер|бер|енгіз)", 5),
        Rule("kk: шот/карта бұғатталды", "(?:шот|карта|есепшот)[\\p{L}\\p{N}_]*\\s+(?:[\\p{L}\\p{N}_]+\\s+)?(?:бұғатта|блокта|жабыл)", 4),
        Rule("kk: қауіпсіздік қызметі", "қауіпсіздік\\s+қызмет", 4),
        Rule("kk: қауіпсіз шотқа аудару", "(?:қауіпсіз|арнайы|резервтік)\\s+шот", 5),
        Rule("kk: ұтыс/сыйлық", "(?:ұтыс|сыйлық|жүлде)[\\p{L}\\p{N}_]*\\s+(?:ұтт|ұтып|алд|берем)", 3),
        Rule("kk: несие рәсімделді", "(?:несие|кредит)[\\p{L}\\p{N}_]*\\s+(?:рәсімде|ресімде|берілді)", 3),
        Rule("kk: шұғыл", "(?:шұғыл|дереу|тез арада)", 1),
        // Russian
        Rule("ru: код из СМС", "код[\\p{L}\\p{N}_]*\\s+(?:из|с|в)\\s+(?:смс|sms|сообщени)", 5),
        Rule("ru: назовите код", "(?:назов|сообщ|продикт|скаж|отправ)[\\p{L}\\p{N}_]*\\s+(?:мне\\s+|нам\\s+)?(?:код|пароль|cvv|cvc|пин)", 5),
        Rule("ru: служба безопасности", "служб[\\p{L}\\p{N}_]*\\s+безопасност[\\p{L}\\p{N}_]*", 4),
        Rule("ru: карта/счёт заблокирован", "(?:карт|сч[её]т)[\\p{L}\\p{N}_]*\\s+(?:[\\p{L}\\p{N}_]+\\s+)?заблокир", 4),
        Rule("ru: подозрительная операция", "подозрительн[\\p{L}\\p{N}_]*\\s+(?:операц|перевод|транзакц|попытк)", 3),
        Rule("ru: безопасный счёт", "(?:безопасн|резервн)[\\p{L}\\p{N}_]*\\s+сч[её]т", 5),
        Rule("ru: оформлен кредит", "(?:оформлен|одобрен)[\\p{L}\\p{N}_]*\\s+кредит", 3),
        Rule("ru: выигрыш", "(?:выиграл[\\p{L}\\p{N}_]*|ваш\\s+приз|розыгрыш)", 3),
        Rule("ru: срочно", "срочно", 1),
        // English / generic
        Rule("en: share the code", "(?:share|tell|send|give)\\s+(?:me\\s+|us\\s+)?(?:the\\s+|your\\s+)?(?:code|otp|pin|cvv)", 5),
        Rule("link", "(?:https?://|www\\.)\\S+|(?:bit\\.ly|clck\\.ru|tinyurl\\.com|cutt\\.ly)/", 2),
        Rule("bank name", "(?:kaspi|каспи|halyk|халық|халык|jusan|freedom|forte|bcc|egov)", 1),
        // Phase 1 (#2): fake delivery / customs
        Rule("kk: сәлемдеме/кеден", "(?:сәлемдеме|жеткізу|посылка)(?:[\\s\\S]{0,60})(?:кеден|баж|ұстал|кешіктіріл|мекенжай[\\p{L}]*\\s+(?:қате|дұрыс\\s+емес)|жеткізу\\s+ақы)", 3),
        Rule("ru: посылка/таможня", "(?:посылк|посыл|отправлени|доставк)[\\p{L}\\p{N}_]*[\\s\\S]{0,60}?(?:таможн|задержан|удержан|адрес\\s+(?:указан\\s+)?(?:неверн|некорректн|неполн)|не\\s+удалось\\s+доставить|ожидает\\s+оплат)", 3),
        Rule("en: parcel/customs", "(?:parcel|package|delivery|shipment)[\\s\\S]{0,60}?(?:customs|on\\s+hold|held|address\\s+(?:is\\s+)?(?:incorrect|incomplete)|delivery\\s+fee)", 3),
        Rule("pay fee link", "(?:төлеңіз|оплатите|оплатить|pay)\\s*[\\s\\S]{0,40}?(?:https?://|www\\.|\\.(?:kz|ru|com|xyz|top|info)/)", 2),
        // Phase 1 (#2): government / tax / fines / eGov impersonation
        Rule("kk: салық/айыппұл", "(?:салық|айыппұл|берешек)[\\p{L}\\p{N}_]*[\\s\\S]{0,50}?(?:төлеңіз|төлеу керек|төлемесе|өтеңіз|өтемесе|қарыз)", 3),
        Rule("ru: налог/штраф/задолженность", "(?:налог|штраф|задолженност|недоимк)[\\p{L}\\p{N}_]*[\\s\\S]{0,50}?(?:оплат|погас|взыск|арест)", 3),
        Rule("en: tax/fine", "(?:tax|fine|penalty|refund)[\\s\\S]{0,50}?(?:pay|overdue|outstanding|claim|unpaid)", 3),
        Rule("egov impersonation", "(?:egov|егов|e-gov|цон)[\\s\\S]{0,60}?(?:код|пароль|растау|подтвер|заблок|бұғат|войдите|кіріңіз)", 3),
        // Phase 1 (#2): account / SIM / bonus impersonation
        Rule("kk: аккаунт бұғатталады", "(?:аккаунт|тіркелгі|нөмір)[\\p{L}\\p{N}_]*[\\s\\S]{0,40}?(?:бұғатталады|жойыл|өшіріл|блоктал)", 3),
        Rule("ru: аккаунт будет заблокирован", "(?:аккаунт|учетн[\\p{L}]*\\s+запись|номер)[\\s\\S]{0,40}?(?:будет\\s+(?:заблокирован|удален|удалён|отключен|отключён)|заблокируют)", 3),
        Rule("en: account suspended", "(?:account|number)\\s+(?:will\\s+be\\s+|has\\s+been\\s+)?(?:suspended|locked|disabled|deactivated|closed)", 3),
        Rule("bonus expiry", "(?:бонус|bonus)[\\p{L}\\p{N}_]*[\\s\\S]{0,40}?(?:сгор|жойыл|өшіп|expire)", 2),
        Rule("confirm identity", "(?:растаңыз|растау\\s+үшін|подтвердите\\s+(?:личность|данные|аккаунт)|confirm\\s+(?:your\\s+)?(?:identity|account|details)|verify\\s+your\\s+(?:account|identity))", 2),
    )

    // ---- Phase 3 additions -------------------------------------------------------------------------------------

    /** Rules that mean "someone asks you to hand over a code". A negated form ("не сообщайте код") is a bank warning, not a request. */
    private val CODE_REQUEST_RULES = setOf("ru: назовите код", "kk: кодты айтыңыз", "en: share the code", "ru: код из СМС")
    private val NEGATION_BEFORE = rxI("(?:^|[^\\p{L}])(?:не|никогда\\s+не|ешкімге|never|do\\s+not|don't|not)\\s+(?:\\p{L}+\\s+){0,1}$")

    /** Phase 3: extra ways of asking for a code that the original rules missed. */
    private val EXTRA_CODE_REQUEST = listOf(
        Rule("ru: сообщите код оператору", "(?<!не\\s)(?:сообщ|назов|продикт|скаж|отправ|переда)[\\p{L}\\p{N}_]*\\s+(?:его|её|ее|этот|код)\\s+(?:\\p{L}+\\s+){0,2}?(?:оператор|сотрудник|менеджер|специалист)", 5),
        Rule("kk: кодты хабарлаңыз", "(?:код|құпиясөз)[\\p{L}]*\\s+(?:\\p{L}+\\s+){0,2}?(?:операторға|қызметкерге|маманға)\\s+(?:\\p{L}+\\s+){0,1}?(?:айт|хабарла|жібер)", 5),
        Rule("en: reply with the code", "(?:reply|respond)\\s+with\\s+(?:the\\s+|your\\s+)?(?:code|otp|pin)", 5),
    )

    private const val BRANDS = "(?:kaspi|kaspy|kasp1|halyk|halik|homebank|egov|e-gov|jusan|freedom|forte|bcc|kazpost|qazpost|enpf)"
    private const val RISKY_TLD = "(?:xyz|top|online|site|click|icu|shop|info|live|buzz|cfd|sbs|bond|cyou|rest|monster|quest|lol|fun|space|website|link|club|work|tk|ml|ga|cf|gq)"
    /** Look-alike domains: a bank / eGov name inside a domain on a cheap or unusual TLD (kaspi-kz.xyz, egov-kz.top, kaspi.kz-bonus.site). */
    private val LOOKALIKE = rxI("(?<![\\p{L}\\p{N}])(?:[a-z0-9-]+\\.)*" + BRANDS + "[a-z0-9.-]*\\." + RISKY_TLD + "(?![a-z])")
    /** Punycode (IDN homograph) domains, e.g. xn--80ak6aa92e.com. */
    private val PUNYCODE = rxI("(?<![a-z0-9])xn--[a-z0-9-]{2,}")
    /** Any link, including bare domains on risky TLDs and shorteners. */
    private val ANY_LINK = rxI("(?:https?://|www\\.)\\S+|(?:bit\\.ly|clck\\.ru|tinyurl\\.com|cutt\\.ly|goo\\.su|is\\.gd|t\\.co)/|(?<![\\p{L}\\p{N}@])[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\." + RISKY_TLD + "(?![a-z])")

    private val URGENCY = rxI("(?:шұғыл|шугыл|дереу|тез\\s+арада|жедел|срочно|немедленно|сейчас\\s+же|urgent|immediately|right\\s+now|в\\s+течение\\s+\\d+\\s+(?:час|минут)|\\d+\\s+(?:сағат|минут)\\s+ішінде)")
    private val MONEY_REQUEST = rxI("(?:перевед|перевод[\\p{L}]*\\s+(?:деньги|средства)|оплат|пополн|аудар|төлеңіз|толениз|аударыңыз|transfer|pay(?![a-z])|send\\s+money|реквизит|номер\\s+карты|карта\\s+нөмір)")
    private val CODE_WORD = rxI("(?<!\\p{L})(?:код|коды|code|otp|пароль|құпиясөз|құпия\\s+сөз|cvv|cvc|пин|pin)(?!\\p{L})")

    /** Sender names that pretend to be a bank or government service but are not the official short names. */
    private val OFFICIAL_SENDERS = setOf("kaspi", "kaspi.kz", "kaspibank", "halyk", "halykbank", "homebank", "egov", "egov.kz", "1414", "jusan", "freedom", "forte", "bcc", "bcc.kz", "kazpost")
    private val SENDER_BRAND = rxI(BRANDS + "|gov|bank|банк|налог|police|полиц")

    private fun negated(t: String, start: Int): Boolean {
        val from = maxOf(0, start - 30)
        return NEGATION_BEFORE.containsMatchIn(t.substring(from, start))
    }

    private fun ruleHits(rule: Rule, t: String): Boolean {
        val ms = rule.regex.findAll(t).toList()
        if (ms.isEmpty()) return false
        if (rule.id !in CODE_REQUEST_RULES) return true
        // Count only if at least one occurrence is not negated.
        return ms.any { !negated(t, it.range.first) }
    }

    fun analyze(text: String): ScamVerdict = analyze(text, null)

    /**
     * Phase 3: [sender] is the SMS originating address / sender name (optional). A sender that uses a bank or eGov name
     * but is not one of the official sender names adds a spoofing signal; it never raises the level on its own.
     */
    fun analyze(text: String, sender: String?): ScamVerdict {
        val t = text.replace('ё', 'е').replace('Ё', 'Е')
        val reasons = mutableListOf<String>()
        var score = 0
        for (r in rules) if (ruleHits(r, t)) { score += r.weight; reasons += r.id }
        for (r in EXTRA_CODE_REQUEST) if (r.regex.containsMatchIn(t) && reasons.none { it in CODE_REQUEST_RULES }) { score += r.weight; reasons += r.id }

        val lookalike = LOOKALIKE.containsMatchIn(t)
        val puny = PUNYCODE.containsMatchIn(t)
        if (lookalike) { score += 3; reasons += "lookalike link" }
        if (puny) { score += 3; reasons += "punycode link" }

        val link = lookalike || puny || ANY_LINK.containsMatchIn(t) || "link" in reasons
        val urgent = URGENCY.containsMatchIn(t)
        val asksCode = reasons.any { it in CODE_REQUEST_RULES || it.endsWith("оператору") || it.endsWith("хабарлаңыз") || it.endsWith("the code") } ||
            EXTRA_CODE_REQUEST.any { it.regex.containsMatchIn(t) }
        val money = MONEY_REQUEST.containsMatchIn(t)
        if (link && urgent && (asksCode || money || CODE_WORD.containsMatchIn(t))) {
            score = maxOf(score, 5) + 1
            reasons += "combo: link + urgency + code/money"
        }

        val s = sender?.trim()?.lowercase().orEmpty()
        if (s.isNotEmpty() && !s.all { it.isDigit() || it == '+' } && s !in OFFICIAL_SENDERS && SENDER_BRAND.containsMatchIn(s)) {
            score += 2
            reasons += "sender spoofing"
        }

        val level = when {
            score >= 5 -> ScamLevel.HIGH
            score >= 3 -> ScamLevel.SUSPICIOUS
            else -> ScamLevel.NONE
        }
        return ScamVerdict(score, level, reasons)
    }
}
