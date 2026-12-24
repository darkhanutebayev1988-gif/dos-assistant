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
        Rule("en: parcel/customs", "(?:parcel|package|delivery|shipment)[\\s\\S]{0,60}?(?:customs|on\\s+hold|held|address\\s+(?:is\\s+)?(?:incorrect|incomplete|invalid)|delivery\\s+fee|failed\\s+delivery|unable\\s+to\\s+deliver)", 3),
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

    fun analyze(text: String): ScamVerdict {
        val t = text.replace('ё', 'е').replace('Ё', 'Е')
        val hits = rules.filter { it.regex.containsMatchIn(t) }
        val score = hits.sumOf { it.weight }
        val level = when {
            score >= 5 -> ScamLevel.HIGH
            score >= 3 -> ScamLevel.SUSPICIOUS
            else -> ScamLevel.NONE
        }
        return ScamVerdict(score, level, hits.map { it.id })
    }
}
