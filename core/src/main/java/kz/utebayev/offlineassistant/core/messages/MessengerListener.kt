package kz.utebayev.offlineassistant.core.messages

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.android.CoreSettings
import kz.utebayev.offlineassistant.core.audit.AuditLogger
import kz.utebayev.offlineassistant.core.crash.CrashHandler
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import kz.utebayev.offlineassistant.core.voice.SpeechActivity
import kz.utebayev.offlineassistant.core.voice.TtsSpeaker
import kz.utebayev.offlineassistant.core.voice.VoiceLanguage

/**
 * Stage 4. Reads notifications ONLY from the owner's allowlisted messengers. Message text is DATA
 * (Origin.INCOMING_MESSAGE): it is announced and shown, never parsed as a command. Nothing here can send.
 */
class MessengerListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tts: TtsSpeaker? = null

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try { if (sbn != null) handle(sbn) } catch (t: Throwable) { CrashHandler.recordNonFatal(this, "notification listener", t) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) { sbn?.let { Inbox.inbox.notificationRemoved(it.key) } }

    private fun handle(sbn: StatusBarNotification) {
        val settings = CoreSettings(this)
        // Announcements off: still remember allowlisted messages for "кім жазды".
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val (sender, text) = extract(n) ?: return
        val deny = BankingDenylist(settings.extraDenylist)
        val d = IncomingFilter.decide(sbn.packageName, sender, text, settings.messengerAllowlist, deny)
        if (d !is FilterResult.Announce) {
            if (d is FilterResult.Skip && (d.reason == "code" || d.reason == "banking_app")) audit("skipped", "app=" + sbn.packageName + "; reason=" + d.reason)
            return
        }
        val reply = findReply(n)?.let { RemoteReply(applicationContext, it) }
        val m = Inbox.inbox.add(sbn.key, sbn.packageName, sender, text, System.currentTimeMillis(), d.scam, reply) ?: return
        Inbox.events.tryEmit(m)
        audit(if (settings.announceEnabled) "announced" else "received_not_announced", "app=" + m.app + "; sender=" + m.sender + "; chars=" + m.text.length + "; scam=" + m.scam.level + "; reply=" + (reply != null))
        if (settings.announceEnabled && settings.ttsEnabled && !SpeechActivity.micActive) {
            val sp = speaker(settings)
            sp.speak(Announcement.text(m.sender, m.app, m.text, settings.announceReadText && !callActive()))
            if (Inbox.isWarning(m)) sp.speak(kz.utebayev.offlineassistant.core.android.AppLang.context(this).getString(R.string.tts_scam_alert))
        }
    }

    private fun speaker(s: CoreSettings): TtsSpeaker = tts ?: TtsSpeaker(this, when (s.voiceLang) {
        "ru" -> VoiceLanguage.RUSSIAN; "en" -> VoiceLanguage.ENGLISH; else -> VoiceLanguage.KAZAKH
    }) {}.also { tts = it }

    /** Phase 3: true while a cellular or VoIP call is active, so message text is not read aloud to bystanders. */
    private fun callActive(): Boolean = runCatching {
        val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        am.mode == android.media.AudioManager.MODE_IN_CALL || am.mode == android.media.AudioManager.MODE_IN_COMMUNICATION
    }.getOrDefault(false)

    private fun audit(ev: String, detail: String) {
        scope.launch { runCatching { AuditLogger.get(applicationContext).log("messages", ev, detail) } }
    }

    override fun onDestroy() { tts?.shutdown(); tts = null; scope.cancel(); super.onDestroy() }

    companion object {
        fun extract(n: Notification): Pair<String, String>? {
            val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
            val last = style?.messages?.lastOrNull()
            if (last != null && last.text != null) {
                val who = last.person?.name?.toString() ?: n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return null
                val conv = style.conversationTitle?.toString()
                val sender = if (style.isGroupConversation && !conv.isNullOrBlank() && conv != who) "$conv: $who" else who
                return sender to last.text.toString()
            }
            val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return null
            val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return null
            return title to text
        }

        fun findReply(n: Notification): NotificationCompat.Action? {
            val actions = (0 until NotificationCompat.getActionCount(n)).mapNotNull { NotificationCompat.getAction(n, it) } +
                NotificationCompat.WearableExtender(n).actions
            return actions.firstOrNull { a -> a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true }
        }

        fun accessGranted(ctx: Context): Boolean =
            androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    }
}

/** Direct reply via the notification's RemoteInput action. Only called by the owner-confirmed flow in the UI. */
class RemoteReply(private val ctx: Context, private val action: NotificationCompat.Action) : ReplyHandle {
    override fun send(text: String) {
        val inputs = action.remoteInputs ?: throw ReplyExpired()
        val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        val bundle = Bundle()
        inputs.forEach { bundle.putCharSequence(it.resultKey, text) }
        RemoteInput.addResultsToIntent(inputs, intent, bundle)
        RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        try { action.actionIntent!!.send(ctx, 0, intent) } catch (e: PendingIntent.CanceledException) { throw ReplyExpired() }
    }
}
