package kz.utebayev.offlineassistant.core.messages

import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamLevel
import kz.utebayev.offlineassistant.core.security.ScamVerdict
import kz.utebayev.offlineassistant.core.security.SecretGuard
import kz.utebayev.offlineassistant.core.util.rxI
import kotlinx.coroutines.flow.MutableSharedFlow

object MessengerApps {
    val KNOWN: List<Pair<String, String>> = listOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "org.telegram.messenger" to "Telegram",
        "org.thunderdog.challegram" to "Telegram X",
        "org.thoughtcrime.securesms" to "Signal",
        "com.viber.voip" to "Viber",
    )
    val DEFAULT: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b")
    fun label(pkg: String): String = KNOWN.firstOrNull { it.first == pkg }?.second ?: pkg
}

/** Sending a direct reply through the notification's RemoteInput action (Android implementation in RemoteReply). */
interface ReplyHandle {
    /** Throws ReplyExpired when the notification/action no longer exists. */
    fun send(text: String)
}
class ReplyExpired : Exception("reply action expired")

data class IncomingMessage(
    val id: Long, val key: String, val pkg: String, val app: String, val sender: String, val text: String,
    val timeMs: Long, val scam: ScamVerdict, @Volatile var reply: ReplyHandle?,
)

sealed interface FilterResult {
    data class Skip(val reason: String) : FilterResult
    data class Announce(val scam: ScamVerdict) : FilterResult
}

/** Pure (unit-tested) decision for an incoming notification. */
object IncomingFilter {
    private val CODE_WORDS = rxI("(?:код|kod|code|otp|пароль|password|растау|подтвержд|verification|құпия|parol)")
    private val SHORT_NUMBER = Regex("(?<!\\d)\\d{4,8}(?!\\d)")
    private val SUMMARY = rxI("^\\d+\\s+(?:new\\s+messages?|жаңа\\s+хабарлама|нов(?:ых|ое)\\s+сообщ)")

    fun looksLikeCode(text: String): Boolean =
        SecretGuard.containsSecret(text) || kz.utebayev.offlineassistant.core.security.ScamAlertFormat.containsSecret(text) || (CODE_WORDS.containsMatchIn(text) && SHORT_NUMBER.containsMatchIn(text))

    fun decide(pkg: String, sender: String?, text: String?, allowlist: Set<String>, denylist: BankingDenylist): FilterResult {
        if (denylist.isDenied(pkg, null)) return FilterResult.Skip("banking_app")
        if (pkg !in allowlist) return FilterResult.Skip("not_allowlisted")
        val t = text?.trim().orEmpty()
        if (t.isEmpty() || sender.isNullOrBlank()) return FilterResult.Skip("empty")
        if (SUMMARY.containsMatchIn(t)) return FilterResult.Skip("summary")
        if (looksLikeCode(t)) return FilterResult.Skip("code")
        return FilterResult.Announce(ScamDetector.analyze(t, sender))
    }
}

/** Kazakh case endings for names (pure, unit-tested). */
object KazakhGrammar {
    private const val BACK = "аоұыяуaouy"
    private const val FRONT = "әөүіеиэeiö"
    private fun front(w: String): Boolean {
        for (c in w.lowercase().reversed()) { if (c in FRONT) return true; if (c in BACK) return false }
        return true
    }
    /** "Айгүл" -> "Айгүл-ден", "Асхат" -> "Асхат-тан", "Дана" -> "Дана-дан", "Мерей" -> "Мерей-ден". */
    fun ablative(name: String): String {
        val n = name.trim()
        val last = n.lowercase().lastOrNull() ?: return n
        val f = front(n)
        val suffix = when {
            last in "мнң" || last in "mn" -> if (f) "нен" else "нан"
            last in "аәеиоөұүыіэюяуaeiouy" || last in "лрйжзlrjz" -> if (f) "ден" else "дан"
            else -> if (f) "тен" else "тан"
        }
        return n + "-" + suffix
    }
}

object Announcement {
    fun text(sender: String, app: String, body: String, readText: Boolean = true): String {
        val head = KazakhGrammar.ablative(sender) + " " + app + " хабары"
        return if (readText) head + ": " + kz.utebayev.offlineassistant.core.security.ScamAlertFormat.redactSecrets(body).take(300) else head + " келді"
    }
}

/** Recent messages: memory only (never written to disk), short retention. */
class MessageInbox(private val retentionMs: Long = 2 * 60 * 60_000L, private val max: Int = 30) {
    private val list = ArrayList<IncomingMessage>()
    private var nextId = 1L

    @Synchronized fun add(key: String, pkg: String, sender: String, text: String, now: Long, scam: ScamVerdict, reply: ReplyHandle?): IncomingMessage? {
        prune(now)
        if (list.any { it.key == key && it.text == text }) { list.filter { it.key == key }.forEach { it.reply = reply ?: it.reply }; return null }
        val m = IncomingMessage(nextId++, key, pkg, MessengerApps.label(pkg), sender, text, now, scam, reply)
        list += m
        while (list.size > max) list.removeAt(0)
        return m
    }
    @Synchronized fun recent(now: Long): List<IncomingMessage> { prune(now); return list.toList() }
    @Synchronized fun byId(id: Long): IncomingMessage? = list.firstOrNull { it.id == id }
    @Synchronized fun last(now: Long): IncomingMessage? { prune(now); return list.lastOrNull() }
    /** Latest message whose sender starts with / contains the spoken name (case-insensitive). */
    @Synchronized fun findBySender(name: String, now: Long): IncomingMessage? {
        prune(now)
        val q = name.trim().lowercase()
        if (q.isEmpty()) return null
        return list.lastOrNull { it.sender.lowercase().startsWith(q) } ?: list.lastOrNull { it.sender.lowercase().contains(q) }
    }
    @Synchronized fun notificationRemoved(key: String) { list.filter { it.key == key }.forEach { it.reply = null } }
    @Synchronized fun clear() = list.clear()
    private fun prune(now: Long) { list.removeAll { now - it.timeMs > retentionMs } }
}

object Inbox {
    val inbox = MessageInbox()
    val events = MutableSharedFlow<IncomingMessage>(extraBufferCapacity = 16)
    fun isWarning(m: IncomingMessage) = m.scam.level != ScamLevel.NONE
}
