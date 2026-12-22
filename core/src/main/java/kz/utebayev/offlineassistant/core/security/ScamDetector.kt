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
