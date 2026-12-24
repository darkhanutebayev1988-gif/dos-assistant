package kz.utebayev.offlineassistant.core.policy

/**
 * Phase 2: Kazakh (and mixed kk/ru) time phrases that the older patterns missed. Input is the text AFTER
 * [kz.utebayev.offlineassistant.core.voice.VoiceText.normalize] (number words already digits) and command normalization.
 * Pure and unit-tested.
 *
 * Reminders, Kazakh verb-final order:
 *   «бес минуттан кейін еске сал дәрі ішу»  -> 5 min, «дәрі ішу»
 *   «жарым сағаттан кейін еске сал»          -> 30 min
 *   «бір жарым сағаттан соң еске салшы»      -> 90 min
 *   «через 10 минут напомни позвонить»       -> 10 min (Russian reversed order, mixed speech)
 * The verb must be the POSITIVE «еске сал…»; «еске салма» never matches.
 */
object KazakhTime {
    data class Reminder(val delayMinutes: Long, val text: String)

    private const val VERB = "еске\\s+сал(?:шы|ңыз|ңызшы|ыңыз|ыңызшы|саңшы|айын|а\\s+сал\\p{L}*|ып\\s+(?:қой|қойшы|жібер|жіберші))?"
    private const val KK_VERB = "(?:еске\\s+сал\\p{L}*|напомни(?:те)?|remind(?:\\s+me)?)"
    private val LEAD = "(?:(?:маған|мені|маган|пожалуйста|дос)\\s+)*"

    /** «[N] [жарым] минуттан/сағаттан кейін/соң еске сал [text]» */
    private val KK_SOV = kz.utebayev.offlineassistant.core.util.rxI(
        "^" + LEAD + "(?:(\\d{1,4})\\s+)?(жарым|жарты)?\\s*(минут|секунд|сағат)(?:тан|тен|дан|ден|нан|нен)\\s+(?:кейін|соң|сон)\\s+" +
            VERB + "(?:\\s*[:,—-]?\\s*(.+))?$"
    )

    /** «через N минут/часов напомни [text]» / «через полчаса напомни» */
    private val RU_REV = kz.utebayev.offlineassistant.core.util.rxI(
        "^" + LEAD + "через\\s+(?:(\\d{1,4})\\s+)?(пол)?(минут\\p{L}*|час\\p{L}*|полчаса)\\s+(?:мне\\s+)?напомни(?:те)?(?:\\s*[:,—-]?\\s*(.+))?$"
    )

    /** «еске сал N минуттан/сағаттан [кейін/соң]» with no reminder text: the older pattern stored «кейін» as the text. */
    private val KK_NO_TEXT = kz.utebayev.offlineassistant.core.util.rxI(
        "^" + KK_VERB + "\\s+(?:через|in|after)?\\s*(\\d{1,4})\\s*(минут\\p{L}*|сағат\\p{L}*|час\\p{L}*)(?:\\s+(?:кейін|соң|сон|later|after))?$"
    )

    /** Mixed kk/ru: «напомни [N] [жарым] минуттан/сағаттан кейін/соң [text]». */
    private val RU_VERB_KK_TIME = kz.utebayev.offlineassistant.core.util.rxI(
        "^" + LEAD + "(?:напомни(?:те)?|remind(?:\\s+me)?)\\s+(?:(\\d{1,4})\\s+)?(жарым|жарты)?\\s*(минут|секунд|сағат)(?:тан|тен|дан|ден|нан|нен)\\s+(?:кейін|соң|сон)(?:\\s*[:,—-]?\\s*(.+))?$"
    )

    /** Mixed kk/ru: «через N минут/часов еске сал [text]» / «через полчаса еске сал». */
    private val RU_TIME_KK_VERB = kz.utebayev.offlineassistant.core.util.rxI(
        "^" + LEAD + "через\\s+(?:(\\d{1,4})\\s+)?(пол)?(минут\\p{L}*|час\\p{L}*|полчаса)\\s+" + VERB + "(?:\\s*[:,—-]?\\s*(.+))?$"
    )

    private val TRAIL_AFTER = kz.utebayev.offlineassistant.core.util.rxI("^(?:соң|сон)\\s+")

    fun reminder(text: String): Reminder? {
        val t = text.trim().replace(Regex("\\s+"), " ")
        KK_SOV.matchEntire(t)?.let { m ->
            val n = m.groupValues[1].ifEmpty { "1" }.toLongOrNull() ?: return null
            val half = m.groupValues[2].isNotEmpty()
            val unit = m.groupValues[3]
            val minutes = when (unit) {
                "сағат" -> if (half) (if (m.groupValues[1].isEmpty()) 30 else n * 60 + 30) else n * 60
                "секунд" -> return null // seconds are not supported by the reminder scheduler; leave it unrecognized
                else -> { if (half) return null; n }
            }
            if (m.groupValues[1].isEmpty() && !half && unit == "сағат") return@let // «сағаттан кейін» alone: no amount
            if (minutes in 1..(60L * 24 * 30)) return Reminder(minutes, m.groupValues[4].trim())
        }
        RU_REV.matchEntire(t)?.let { m ->
            val half = m.groupValues[2].isNotEmpty() || m.groupValues[3] == "полчаса"
            val hours = m.groupValues[3].startsWith("час")
            val n = m.groupValues[1].ifEmpty { "1" }.toLongOrNull() ?: return null
            val minutes = when {
                half && m.groupValues[1].isEmpty() -> 30
                half -> return null
                hours -> n * 60
                else -> n
            }
            if (minutes in 1..(60L * 24 * 30)) return Reminder(minutes, m.groupValues[4].trim())
        }
        RU_VERB_KK_TIME.matchEntire(t)?.let { m ->
            val n = m.groupValues[1].ifEmpty { "1" }.toLongOrNull() ?: return null
            val half = m.groupValues[2].isNotEmpty()
            val unit = m.groupValues[3]
            val minutes = when (unit) {
                "сағат" -> if (half) (if (m.groupValues[1].isEmpty()) 30 else n * 60 + 30) else n * 60
                "секунд" -> return null
                else -> { if (half) return null; n }
            }
            if (m.groupValues[1].isEmpty() && !half && unit == "сағат") return@let
            if (minutes in 1..(60L * 24 * 30)) return Reminder(minutes, m.groupValues[4].trim())
        }
        RU_TIME_KK_VERB.matchEntire(t)?.let { m ->
            val half = m.groupValues[2].isNotEmpty() || m.groupValues[3] == "полчаса"
            val hours = m.groupValues[3].startsWith("час")
            val n = m.groupValues[1].ifEmpty { "1" }.toLongOrNull() ?: return null
            val minutes = when {
                half && m.groupValues[1].isEmpty() -> 30
                half -> return null
                hours -> n * 60
                else -> n
            }
            if (minutes in 1..(60L * 24 * 30)) return Reminder(minutes, m.groupValues[4].trim())
        }
        KK_NO_TEXT.matchEntire(t)?.let { m ->
            val n = m.groupValues[1].toLong()
            val hours = m.groupValues[2].startsWith("сағат") || m.groupValues[2].startsWith("час")
            val minutes = if (hours) n * 60 else n
            if (minutes in 1..(60L * 24 * 30)) return Reminder(minutes, "")
        }
        return null
    }

    /** «еске сал 3 сағаттан соң шай»: the older pattern left «соң» at the start of the reminder text. */
    fun cleanReminderText(text: String): String = TRAIL_AFTER.replace(text.trim(), "").trim()

    // ---- alarms ----

    private val DAY_MARKS = setOf("ертең", "ертен", "ертеңге", "ертенге", "завтра")

    /**
     * «ертең сағат сегізде оят» / «ертеңге 8-де будильник қой»: «ертең» (tomorrow) is a day marker, not part of the time.
     * The alarm clock sets the next occurrence of that time, which is what "tomorrow at 8" means for a one-shot alarm.
     * Returns the phrase without the day marker, or null when there is none or nothing would remain.
     */
    fun stripDayMarker(text: String): String? {
        val toks = text.trim().split(' ').filter { it.isNotEmpty() }
        if (toks.none { it.lowercase() in DAY_MARKS }) return null
        val rest = toks.filter { it.lowercase() !in DAY_MARKS }
        return if (rest.isEmpty()) null else rest.joinToString(" ")
    }
}
