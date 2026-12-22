package kz.utebayev.offlineassistant.core.contacts

/** Pure description of the WhatsApp launch chain (unit-tested): order of attempts and which text to show. */
object WaPlan {
    enum class Kind { CALL_ROW, CHAT_ROW, WAME, SCHEME, API }
    /** What the owner is told. CALL = WhatsApp call screen, CHAT = WhatsApp chat opened, NONE = nothing opened. */
    enum class Outcome { CALL, CHAT, NONE }

    data class Step(val kind: Kind, val target: String, val pkg: String?, val grant: Boolean) {
        val label: String get() = kind.name.lowercase() + ":" + target + ":" + (pkg ?: "any") + (if (grant) "+grant" else "")
    }

    private val PKGS = listOf("com.whatsapp", "com.whatsapp.w4b")

    /**
     * Order: call rows (only if the phone has not already refused them with a permission denial), chat/profile row,
     * wa.me link, whatsapp:// link. Each data-row step is tried with and without the read-URI grant, per package and without package.
     */
    fun steps(callRows: List<String>, chatRow: String?, digits: String?, skipCallRows: Boolean): List<Step> {
        val out = ArrayList<Step>()
        fun rows(kind: Kind, ids: List<String>) {
            for (id in ids) for (grant in listOf(false, true)) {
                for (p in PKGS) out += Step(kind, id, p, grant)
                out += Step(kind, id, null, grant)
            }
        }
        if (!skipCallRows) rows(Kind.CALL_ROW, callRows)
        // v11: phone-number links come BEFORE the contacts data-row chat (that row opened WhatsApp and it closed itself after ~0.8 s).
        if (digits != null) {
            out += Step(Kind.API, digits, "com.whatsapp", false)
            out += Step(Kind.SCHEME, digits, "com.whatsapp", false)
            out += Step(Kind.API, digits, null, false)
            out += Step(Kind.SCHEME, digits, null, false)
            out += Step(Kind.WAME, digits, "com.whatsapp", false)
        }
        if (chatRow != null) rows(Kind.CHAT_ROW, listOf(chatRow))
        return out
    }

    /** [succeeded] is the step whose startActivity returned without an exception, or null if none did. */
    fun outcome(succeeded: Step?): Outcome = when (succeeded?.kind) {
        null -> Outcome.NONE
        Kind.CALL_ROW -> Outcome.CALL
        else -> Outcome.CHAT
    }

    /** Short failure text that keeps the exception class: "SecurityException: Permission Denial…" cut to [max] chars. */
    fun shortError(cls: String, msg: String?, max: Int = 70): String {
        val m = (msg ?: "").replace('\n', ' ').replace(Regex("dat=\\S+"), "dat=…").replace(Regex("typ=\\S+"), "typ=…")
        val t = if (m.isEmpty()) cls else cls + ": " + m
        return if (t.length > max) t.take(max - 1) + "…" else t
    }

    /** Splits attempt records into journal lines of at most [max] chars each, never dropping one. */
    fun journalLines(records: List<String>, max: Int = 380): List<String> {
        val lines = ArrayList<String>(); val sb = StringBuilder()
        for (r in records) {
            val piece = if (r.length > max) r.take(max) else r
            if (sb.isNotEmpty() && sb.length + 3 + piece.length > max) { lines += sb.toString(); sb.setLength(0) }
            if (sb.isNotEmpty()) sb.append(" | ")
            sb.append(piece)
        }
        if (sb.isNotEmpty()) lines += sb.toString()
        return lines
    }

    /** Picks the number to use: the one whose raw contact also has a WhatsApp row, otherwise the first usable one. */
    fun chooseNumber(numbers: List<Pair<String, Boolean>>): String? {
        val usable = numbers.mapNotNull { (raw, wa) -> e164(raw)?.let { it to wa } }
        return (usable.firstOrNull { it.second } ?: usable.firstOrNull())?.first
    }

    fun e164(raw: String): String? {
        val plus = raw.trim().startsWith("+")
        var d = raw.filter { it.isDigit() }
        if (d.length < 7) return null
        if (!plus) {
            if (d.length == 11 && d.startsWith("8")) d = "7" + d.substring(1)
            else if (d.length == 10) d = "7" + d
        }
        return d
    }
}

/**
 * Bounce detection (unit-tested). After a launch that returned ok, if Dos (MainActivity) is resumed again within 2.5 s,
 * WhatsApp opened and closed itself: the attempt counts as bounced and the next method is tried, at most 3 more times.
 */
class BounceTracker(private val windowMs: Long = 2500, private val maxRetries: Int = 3) {
    enum class Verdict { STUCK, RETRY, GIVE_UP }
    var retries = 0; private set
    private var launchedAt = -1L
    private var pausedSinceLaunch = false

    fun launched(now: Long) { launchedAt = now; pausedSinceLaunch = false }
    fun paused() { if (launchedAt >= 0) pausedSinceLaunch = true }

    /** MainActivity resumed. Returns null when no launch is being watched. */
    fun resumed(now: Long): Verdict? {
        if (launchedAt < 0) return null
        val dt = now - launchedAt
        if (!pausedSinceLaunch) return null // resume without having left: not a bounce
        launchedAt = -1
        if (dt > windowMs) return Verdict.STUCK
        if (retries >= maxRetries) return Verdict.GIVE_UP
        retries++
        return Verdict.RETRY
    }

    /** Called when the window passed without Dos coming back. */
    fun timeout(now: Long): Verdict? {
        if (launchedAt < 0 || now - launchedAt < windowMs) return null
        launchedAt = -1
        return Verdict.STUCK
    }
}
