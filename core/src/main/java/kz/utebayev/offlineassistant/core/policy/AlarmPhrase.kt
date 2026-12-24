package kz.utebayev.offlineassistant.core.policy

/**
 * Free word order alarm phrases (pure, unit-tested): «таңертең сағат 6-ға будильник қойшы», «кешке 9-ға оят»,
 * «на 6 утра поставь будильник». Also classifies fragments for the 10-second merge in the ViewModel.
 */
object AlarmPhrase {
    data class Time(val hour: Int, val minute: Int)
    data class Parsed(val time: Time?, val alarmWord: Boolean, val timeMarked: Boolean)
    enum class Fragment { ALARM_ONLY, TIME_ONLY }

    private val AM = setOf("таңертең", "таңғы", "ертемен", "ертеңгі", "утром", "утра", "morning")
    private val PM = setOf("кешке", "кешкі", "кеште", "вечером", "вечера", "evening")
    private val NIGHT = setOf("түнде", "түнгі", "ночью", "ночи", "night")
    private val NOON = setOf("түскі", "түсте", "днём", "днем", "дня")
    private val ALARM = Regex("^(?:оят\\p{L}*|оятқыш\\p{L}*|будильник\\p{L}*|разбуди\\p{L}*|alarm|wake)$", RegexOption.IGNORE_CASE)
    private val FILLER = Regex("^(?:қой|қойшы|қойыңыз|қойыңызшы|қою|қойып|берші|беріңіз|тұрғыз\\p{L}*|постав\\p{L}*|сделай\\p{L}*|set|make|put|please|пожалуйста|мені|маған|меня|мне|me|me)$", RegexOption.IGNORE_CASE)
    private val MARK = Regex("^(?:сағат|час|часов|часа|в|на|к|at|for|ға|ге|де|да|те|та|қа|ке)$", RegexOption.IGNORE_CASE)
    private val TIME = Regex("^(\\d{1,2})(?::(\\d{2}))?(-?(?:ға|ге|қа|ке|да|де|та|те))?$", RegexOption.IGNORE_CASE)
    private val HALF = Regex("^жарым(?:да|де)?$", RegexOption.IGNORE_CASE)

    /** Null when some word is not part of an alarm phrase (labels, other commands). */
    fun parse(text: String): Parsed? {
        val toks = text.lowercase().replace('ё', 'е').split(' ').filter { it.isNotEmpty() }
        if (toks.isEmpty()) return null
        var am = false; var pm = false; var night = false; var noon = false
        var alarm = false; var marked = false
        var h: Int? = null; var m = 0; var half = false
        for (t in toks) {
            when {
                t in AM -> { am = true; marked = true }
                t in PM -> { pm = true; marked = true }
                t in NIGHT -> { night = true; marked = true }
                t in NOON -> { noon = true; marked = true }
                ALARM.matches(t) -> alarm = true
                FILLER.matches(t) -> {}
                MARK.matches(t) -> marked = true
                HALF.matches(t) -> half = true
                TIME.matches(t) -> {
                    if (h != null) return null
                    val g = TIME.matchEntire(t)!!
                    h = g.groupValues[1].toInt()
                    if (g.groupValues[2].isNotEmpty()) { m = g.groupValues[2].toInt(); marked = true }
                    if (g.groupValues[3].isNotEmpty()) marked = true
                }
                else -> return null
            }
        }
        if (h == null) return Parsed(null, alarm, marked)
        if (half) m = 30
        var hour = h
        if (hour !in 0..23 || m !in 0..59) return null
        if (pm && hour in 1..11) hour += 12
        else if (night && hour in 6..11) hour += 12
        else if (night && hour == 12) hour = 0
        else if (noon && hour in 1..5) hour += 12
        else if (am && hour == 12) hour = 0
        return Parsed(Time(hour, m), alarm, marked)
    }

    /** A complete alarm command: alarm word + time. */
    fun full(text: String): Time? = parse(text)?.let { if (it.alarmWord && it.time != null) it.time else null }

    fun fragment(text: String): Fragment? {
        val p = parse(text) ?: return null
        return when {
            p.alarmWord && p.time == null -> Fragment.ALARM_ONLY
            !p.alarmWord && p.time != null && p.timeMarked -> Fragment.TIME_ONLY
            else -> null
        }
    }

    /** Merge decision: the earlier fragment (<= 10 s old) and this one complement each other. Returns the combined text. */
    fun merge(prevText: String, prevAgeMs: Long, thisText: String): String? {
        if (prevAgeMs > 10_000 || prevAgeMs < 0) return null
        val a = fragment(prevText) ?: return null
        val b = fragment(thisText) ?: return null
        if (a == b) return null
        val combined = prevText.trim() + " " + thisText.trim()
        return if (full(combined) != null) combined else null
    }
}
