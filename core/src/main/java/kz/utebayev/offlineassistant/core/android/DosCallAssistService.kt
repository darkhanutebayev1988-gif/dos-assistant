package kz.utebayev.offlineassistant.core.android

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.graphics.Rect
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kz.utebayev.offlineassistant.core.audit.AuditLogger
import kz.utebayev.offlineassistant.core.contacts.CallAssist
import kz.utebayev.offlineassistant.core.contacts.CallAssistToken
import kz.utebayev.offlineassistant.core.contacts.CallButtons
import kz.utebayev.offlineassistant.core.security.BankingDenylist

/**
 * Presses WhatsApp's own voice/video call button after Dos opened the chat. Strictly limited:
 * only com.whatsapp / com.whatsapp.w4b (see res/xml/dos_call_assist.xml), only while a one-shot token is armed,
 * never types, never reads or stores message text (only the chat header is compared with the contact name).
 */
class DosCallAssistService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastRun = 0L
    private var mismatchLogged = false
    private var foundLogged = false

    private fun j(ev: String, detail: String = "") {
        scope.launch { runCatching { AuditLogger.get(applicationContext).log("a11y", ev, detail) } }
    }

    override fun onServiceConnected() { instance = this; j("service_connected") }
    override fun onInterrupt() {}
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        CallAssist.token.disarm()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
        CallAssist.token.disarm()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        val pkg = e?.packageName?.toString() ?: return
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") return
        val now = SystemClock.elapsedRealtime()
        val token = CallAssist.token
        val phase = token.phase(now)
        if (phase == CallAssistToken.Phase.IDLE) { mismatchLogged = false; foundLogged = false; return }
        if (now - lastRun < 200) return
        lastRun = now
        val root = rootInActiveWindow ?: return
        try {
            if (root.packageName?.toString() != pkg) return
            if (phase == CallAssistToken.Phase.ARMED) armed(root, token, now) else confirm(root, token, now)
        } finally { runCatching { root.recycle() } }
    }

    private fun armed(root: AccessibilityNodeInfo, token: CallAssistToken, now: Long) {
        // 1) the chat header must be the contact we meant to call
        val headerLimit = resources.displayMetrics.heightPixels * 0.2
        val tops = ArrayList<String>()
        walk(root, 500) { n ->
            val r = Rect(); n.getBoundsInScreen(r)
            if (r.top < headerLimit) n.text?.toString()?.takeIf { it.isNotBlank() }?.let { tops += it }
            false
        }
        if (tops.none { CallButtons.titleMatches(it, token.name, token.digits) }) {
            if (tops.isNotEmpty() && !mismatchLogged) { mismatchLogged = true; j("title_mismatch") }
            return
        }
        // 2) the call button: by id first, then by content description (kk/ru/en)
        var how = "id"
        var target: AccessibilityNodeInfo? = null
        for (id in CallButtons.idCandidates(token.video)) {
            target = root.findAccessibilityNodeInfosByViewId(id)?.firstOrNull { it.isVisibleToUser }
            if (target != null) break
        }
        if (target == null) {
            how = "desc"
            walk(root, 500) { n ->
                if (CallButtons.descMatches(n.contentDescription?.toString(), token.video) && n.isVisibleToUser) { target = n; true } else false
            }
        }
        val t = target ?: return
        if (!foundLogged) { foundLogged = true; j("found", how + "; video=" + token.video) }
        // 3) click it (or its clickable parent), once
        var n: AccessibilityNodeInfo? = t
        var ok = false
        var depth = 0
        while (n != null && depth < 4 && !ok) {
            if (n.isClickable) ok = n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n = n.parent; depth++
        }
        j("clicked", "ok=" + ok + "; via=" + how)
        if (ok) { token.markClicked(now); CallAssist.onClicked?.invoke() }
    }

    /** WhatsApp may ask «Позвонить?»: press its positive button, only inside the short window after our own click. */
    private fun confirm(root: AccessibilityNodeInfo, token: CallAssistToken, now: Long) {
        var button: AccessibilityNodeInfo? = root.findAccessibilityNodeInfosByViewId("android:id/button1")?.firstOrNull { it.isVisibleToUser }
        if (button == null) walk(root, 300) { n ->
            if (n.isClickable && n.isVisibleToUser && CallButtons.confirmLabel(n.text?.toString())) { button = n; true } else false
        }
        val b = button ?: return
        if (b.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { j("confirm_clicked"); token.disarm() }
    }

    /** Depth-first walk; [visit] returns true to stop. Bounded node count. */
    private fun walk(root: AccessibilityNodeInfo, limit: Int, visit: (AccessibilityNodeInfo) -> Boolean) {
        var count = 0
        fun go(n: AccessibilityNodeInfo): Boolean {
            if (++count > limit) return true
            if (visit(n)) return true
            for (i in 0 until n.childCount) { val c = n.getChild(i) ?: continue; if (go(c)) return true }
            return false
        }
        go(root)
    }

    // ---------------- v21 offline screen navigation, reading and safe tap ----------------
    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK).also { j("screen_back", "ok=" + it) }
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME).also { j("screen_home", "ok=" + it) }
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS).also { j("screen_recents", "ok=" + it) }

    fun scroll(down: Boolean, denylist: BankingDenylist): ScreenResult {
        val root = rootInActiveWindow ?: return ScreenResult.Failed
        try {
            val pkg = root.packageName?.toString()
            if (!ScreenPaymentGuard.isPackageAllowed(pkg, denylist)) {
                j("screen_scroll_blocked", "bank")
                return ScreenResult.BlockedBank
            }
            var best: AccessibilityNodeInfo? = null
            var bestArea = -1L
            walk(root, 500) { n ->
                if (n.isScrollable && n.isVisibleToUser) {
                    val r = Rect(); n.getBoundsInScreen(r)
                    val area = r.width().toLong() * r.height().toLong()
                    if (area > bestArea) { bestArea = area; best = n }
                }
                false
            }
            val target = best ?: return ScreenResult.NotFound
            val act = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            val ok = target.performAction(act)
            j("screen_scroll", "down=" + down + "; ok=" + ok)
            return if (ok) ScreenResult.Ok() else ScreenResult.Failed
        } finally { runCatching { root.recycle() } }
    }

    fun readScreen(denylist: BankingDenylist): ScreenResult {
        val root = rootInActiveWindow ?: return ScreenResult.Empty
        try {
            val pkg = root.packageName?.toString()
            if (!ScreenPaymentGuard.isPackageAllowed(pkg, denylist)) {
                j("screen_read_blocked", "bank")
                return ScreenResult.BlockedBank
            }
            val nodes = ArrayList<ScreenNode>()
            walk(root, 600) { n ->
                if (n.isVisibleToUser && !n.isPassword) {
                    val t = n.text?.toString()
                    val d = n.contentDescription?.toString()
                    if (!t.isNullOrBlank() || !d.isNullOrBlank()) {
                        nodes += ScreenNode(t, d, isPassword = false, isVisible = true, isClickable = n.isClickable, isScrollable = n.isScrollable)
                    }
                }
                false
            }
            val summary = ScreenTextSummary.summarize(nodes)
            j("screen_read", "chars=" + summary.length)
            return if (summary.isBlank()) ScreenResult.Empty else ScreenResult.Ok(summary)
        } finally { runCatching { root.recycle() } }
    }

    fun tapByLabel(label: String, denylist: BankingDenylist): ScreenResult {
        if (ScreenPaymentGuard.isPaymentLabel(label) || denylist.matchesQuery(label)) {
            j("screen_tap_blocked", "payment_label")
            return ScreenResult.BlockedPayment
        }
        val root = rootInActiveWindow ?: return ScreenResult.Failed
        try {
            val pkg = root.packageName?.toString()
            if (!ScreenPaymentGuard.isPackageAllowed(pkg, denylist)) {
                j("screen_tap_blocked", "bank")
                return ScreenResult.BlockedBank
            }
            val rawNodes = ArrayList<AccessibilityNodeInfo>()
            val snapshots = ArrayList<ScreenNode>()
            walk(root, 600) { n ->
                if (n.isVisibleToUser && !n.isPassword) {
                    val t = n.text?.toString()
                    val d = n.contentDescription?.toString()
                    if (!t.isNullOrBlank() || !d.isNullOrBlank()) {
                        rawNodes += n
                        snapshots += ScreenNode(t, d, isPassword = false, isVisible = true, isClickable = n.isClickable, isScrollable = n.isScrollable)
                    }
                }
                false
            }
            val idx = ScreenTapMatcher.findBestIndex(snapshots, label) ?: return ScreenResult.NotFound
            val matched = rawNodes[idx]
            val matchedText = snapshots[idx].text?.takeIf { it.isNotBlank() } ?: snapshots[idx].desc.orEmpty()
            // Walk up to a clickable parent, checking every ancestor against the payment guard too.
            var cur: AccessibilityNodeInfo? = matched
            var depth = 0
            while (cur != null && depth < 5) {
                if (ScreenPaymentGuard.isPaymentLabel(cur.text?.toString()) || ScreenPaymentGuard.isPaymentLabel(cur.contentDescription?.toString())) {
                    j("screen_tap_blocked", "payment_node")
                    return ScreenResult.BlockedPayment
                }
                if (cur.isClickable) {
                    val ok = cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    j("screen_tap", "ok=" + ok)
                    return if (ok) ScreenResult.Ok(matchedText) else ScreenResult.Failed
                }
                cur = cur.parent; depth++
            }
            return ScreenResult.Failed
        } finally { runCatching { root.recycle() } }
    }

    companion object {
        @Volatile var instance: DosCallAssistService? = null

        fun isEnabled(ctx: android.content.Context): Boolean {
            val me = ComponentName(ctx, DosCallAssistService::class.java)
            val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return s.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
