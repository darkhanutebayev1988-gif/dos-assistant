package kz.utebayev.offlineassistant.core.android

import kz.utebayev.offlineassistant.core.policy.GateDecision
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.util.rxI

/**
 * v21 pure offline screen-control helpers (no Android imports, 100% JVM unit-tested).
 * Security rules:
 *  - Banking/wallet/payment packages are strictly off-limits (no read, no scroll, no tap).
 *  - Password fields (isPassword == true) are NEVER read or matched.
 *  - Payment/money/transfer/purchase buttons are NEVER tapped.
 */
object ScreenPaymentGuard {
    private val PAYMENT_WORDS = rxI(
        "(?:(?<!\\p{L})(?:төлеу|төле|төлем\\p{L}*|аудару|аудар\\p{L}*|сатып\\s+ал\\p{L}*|несие\\p{L}*|кредит\\p{L}*)(?!\\p{L})|" +
            "(?<!\\p{L})(?:оплат\\p{L}*|платеж\\p{L}*|платёж\\p{L}*|перевес\\p{L}*|перевод\\p{L}*|подтвердить\\s+(?:перевод|оплат\\p{L}*|платеж\\p{L}*)|купить|покупк\\p{L}*|списать|пополнить|вывести)(?!\\p{L})|" +
            "(?<!\\p{L})(?:pay|payment|transfer|checkout|confirm\\s+payment|send\\s+money|purchase|buy\\s+now|withdraw|deposit|wire)(?!\\p{L}))"
    )

    fun isPaymentLabel(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return PAYMENT_WORDS.containsMatchIn(text)
    }

    fun isPackageAllowed(packageName: String?, denylist: BankingDenylist): Boolean =
        !denylist.isDenied(packageName, null)
}

/** Lightweight snapshot of one AccessibilityNodeInfo for pure filtering & matching. */
data class ScreenNode(
    val text: String?,
    val desc: String?,
    val isPassword: Boolean,
    val isVisible: Boolean,
    val isClickable: Boolean = false,
    val isScrollable: Boolean = false,
)

object ScreenTextSummary {
    const val DEFAULT_MAX_CHARS = 380

    /** Deduplicated, concise speakable summary of visible non-password text on screen. */
    fun summarize(nodes: List<ScreenNode>, maxChars: Int = DEFAULT_MAX_CHARS): String {
        val seen = LinkedHashSet<String>()
        val parts = ArrayList<String>()
        for (n in nodes) {
            if (!n.isVisible || n.isPassword) continue
            for (raw in listOf(n.text, n.desc)) {
                val clean = raw?.trim()?.replace(Regex("\\s+"), " ") ?: continue
                if (clean.isEmpty()) continue
                val key = clean.lowercase()
                if (seen.add(key)) parts += clean
            }
        }
        if (parts.isEmpty()) return ""
        val joined = parts.joinToString(". ")
        if (joined.length <= maxChars) return joined
        val cut = joined.take(maxChars)
        val sp = cut.lastIndexOf(' ')
        return (if (sp > maxChars / 2) cut.take(sp) else cut).trimEnd('.', ',', ';', ':') + "…"
    }
}

object ScreenTapMatcher {
    private fun norm(s: String?): String =
        s?.lowercase()?.replace(Regex("[^\\p{L}\\p{N}\\s]+"), " ")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()

    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return d[b.length]
    }

    /**
     * Finds the best visible, non-password, non-payment node matching [query].
     * Returns null if [query] itself is a payment label or no safe node matches.
     */
    fun findBestIndex(nodes: List<ScreenNode>, query: String): Int? {
        val q = norm(query)
        if (q.isEmpty() || ScreenPaymentGuard.isPaymentLabel(query)) return null
        var bestIdx: Int? = null
        var bestRank = Int.MAX_VALUE
        for (i in nodes.indices) {
            val n = nodes[i]
            if (!n.isVisible || n.isPassword) continue
            if (ScreenPaymentGuard.isPaymentLabel(n.text) || ScreenPaymentGuard.isPaymentLabel(n.desc)) continue
            val labels = listOf(norm(n.text), norm(n.desc)).filter { it.isNotEmpty() }
            if (labels.isEmpty()) continue
            var rank = Int.MAX_VALUE
            for (l in labels) {
                val r = when {
                    l == q -> 0
                    l.startsWith(q + " ") || l.endsWith(" " + q) || l.contains(" " + q + " ") -> 1
                    l.startsWith(q) -> 2
                    l.contains(q) -> 3
                    q.length >= 4 && l.length >= 4 && lev(q, l) <= (if (q.length >= 7) 2 else 1) -> 4
                    else -> Int.MAX_VALUE
                }
                if (r < rank) rank = r
            }
            if (rank == Int.MAX_VALUE) continue
            // Prefer clickable nodes on ties
            val tieBroken = rank * 2 + (if (n.isClickable) 0 else 1)
            if (tieBroken < bestRank) { bestRank = tieBroken; bestIdx = i }
        }
        return bestIdx
    }
}

sealed interface ScreenResult {
    data class Ok(val text: String = "") : ScreenResult
    data object BlockedBank : ScreenResult
    data object BlockedPayment : ScreenResult
    data object Empty : ScreenResult
    data object NotFound : ScreenResult
    data object Failed : ScreenResult
}

/** v21: decides whether a wake-word command can run headless without popping open MainActivity. */
enum class BackgroundDecision { RUN_HEADLESS, SPEAK_BLOCKED, OPEN_UI }

object BackgroundEligibility {
    fun decide(result: RouteResult): BackgroundDecision = when (result) {
        is RouteResult.Blocked -> BackgroundDecision.SPEAK_BLOCKED
        is RouteResult.Execute -> if (!result.needsBiometric && isHeadlessIntent(result.intent)) BackgroundDecision.RUN_HEADLESS else BackgroundDecision.OPEN_UI
        else -> BackgroundDecision.OPEN_UI
    }

    fun isHeadlessIntent(intent: LocalIntent): Boolean = when (intent) {
        is LocalIntent.OpenApp,
        is LocalIntent.SetAlarm,
        is LocalIntent.Reminder,
        LocalIntent.ListMessages,
        is LocalIntent.SetAnnounce,
        LocalIntent.ListCalls,
        is LocalIntent.CapabilityQuestion,
        LocalIntent.TrustedList,
        LocalIntent.ScreenBack,
        LocalIntent.ScreenHome,
        LocalIntent.ScreenRecents,
        is LocalIntent.ScreenScroll,
        LocalIntent.ReadScreen,
        is LocalIntent.ScreenTap -> true
        // Requires biometric, UI confirmation, or full chat view:
        is LocalIntent.DraftSms,
        is LocalIntent.Call,
        LocalIntent.CallBack,
        is LocalIntent.ReplyMessage,
        is LocalIntent.WhatsAppCall,
        is LocalIntent.WhatsAppMessage,
        is LocalIntent.AskCloud,
        is LocalIntent.CheckScam,
        is LocalIntent.MoneyRequest,
        LocalIntent.Help,
        LocalIntent.AskNeedsQuestion,
        is LocalIntent.TrustedAdd,
        is LocalIntent.TrustedRemove,
        is LocalIntent.CallHint -> false
    }

    fun canRunHeadless(intent: LocalIntent, gate: GateDecision): Boolean =
        gate == GateDecision.Allow && isHeadlessIntent(intent)
}
