package kz.utebayev.offlineassistant.core.sms

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.android.CoreSettings
import kz.utebayev.offlineassistant.core.android.Notifications
import kz.utebayev.offlineassistant.core.audit.AuditLogger
import kz.utebayev.offlineassistant.core.security.ScamAlertFormat
import kz.utebayev.offlineassistant.core.security.ScamDetector
import kz.utebayev.offlineassistant.core.security.ScamLevel
import kz.utebayev.offlineassistant.core.ui.MainActivity

/** Scans incoming SMS on the phone for scam patterns. SMS text is never executed or sent anywhere. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { handle(context, intent) } catch (t: Throwable) {
            kz.utebayev.offlineassistant.core.crash.CrashHandler.recordNonFatal(context, "SmsReceiver", t)
        }
    }

    private fun handle(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!CoreSettings(context).scamWarnings) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val body = messages.joinToString("") { it.messageBody ?: "" }
        val rawSender = messages.firstOrNull()?.displayOriginatingAddress?.takeIf { it.isNotBlank() }
            ?: messages.firstOrNull()?.originatingAddress
        val v = ScamDetector.analyze(body, rawSender)
        if (v.level == ScamLevel.NONE) return
        val lc = kz.utebayev.offlineassistant.core.android.AppLang.context(context)
        val sender = ScamAlertFormat.cleanSender(rawSender, lc.getString(R.string.scam_unknown_sender))
        val now = System.currentTimeMillis()
        val payload = ScamAlertFormat.ScamAlertPayload(sender, ScamAlertFormat.preview(body), v.level, v.reasons, now)
        val title = lc.getString(if (v.level == ScamLevel.HIGH) R.string.scam_alert_title_high else R.string.scam_alert_title)
        val text = ScamAlertFormat.notificationText(lc.getString(R.string.scam_sender, "").trim(), sender, payload, lc.getString(R.string.scam_advice))

        // v24: tapping the alert opens Dos on a card with sender, redacted SMS and reasons. Unique request code per alert.
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_SCAM_SENDER, payload.sender)
            .putExtra(MainActivity.EXTRA_SCAM_BODY, payload.redactedBody)
            .putExtra(MainActivity.EXTRA_SCAM_LEVEL, payload.level.name)
            .putExtra(MainActivity.EXTRA_SCAM_REASONS, payload.reasons.toTypedArray())
            .putExtra(MainActivity.EXTRA_SCAM_TIME, payload.timestampMs)
        val requestCode = ((now % 1_000_000L).toInt() * 31 + (sender + body).hashCode()).let { if (it == 0) 1 else it }
        val pi = PendingIntent.getActivity(context, requestCode, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        Notifications.show(context, Notifications.CH_SCAM, title, text, alert = true, contentIntent = pi)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AuditLogger.get(context).log("scam", "incoming_sms_warning", "sender=" + sender + "; level=" + v.level + "; rules=" + v.reasons.joinToString("; "))
            } finally {
                pending.finish()
            }
        }
    }
}
