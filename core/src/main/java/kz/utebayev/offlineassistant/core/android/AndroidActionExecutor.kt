package kz.utebayev.offlineassistant.core.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import kz.utebayev.offlineassistant.core.R
import kz.utebayev.offlineassistant.core.policy.ActionSink
import kz.utebayev.offlineassistant.core.policy.ExecResult
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import java.util.concurrent.TimeUnit

/** Performs phone actions. Only ActionDispatcher calls this, and only for owner-originated, gated intents. */
class AndroidActionExecutor(
    private val ctx: Context,
    private val denylist: () -> BankingDenylist,
    /** Context localized to the reply language (kk/ru/en) for result messages. */
    private val strings: () -> Context = { ctx },
) : ActionSink {
    private fun s(id: Int, vararg a: Any): String = strings().getString(id, *a)

    override fun perform(intent: LocalIntent): ExecResult = try {
        when (intent) {
            is LocalIntent.SetAlarm -> setAlarm(intent)
            is LocalIntent.OpenApp -> openApp(intent.query)
            is LocalIntent.Reminder -> reminder(intent)
            is LocalIntent.DraftSms -> sendSms(intent)
            is LocalIntent.Call -> dial(intent.number)
            LocalIntent.ScreenBack -> screenBack()
            LocalIntent.ScreenHome -> screenHome()
            LocalIntent.ScreenRecents -> screenRecents()
            is LocalIntent.ScreenScroll -> screenScroll(intent.down)
            LocalIntent.ReadScreen -> readScreen()
            is LocalIntent.ScreenTap -> screenTap(intent.label)
            is LocalIntent.AskCloud, is LocalIntent.CheckScam, is LocalIntent.MoneyRequest, LocalIntent.Help, LocalIntent.AskNeedsQuestion,
            LocalIntent.ListMessages, is LocalIntent.ReplyMessage, is LocalIntent.WhatsAppCall, is LocalIntent.WhatsAppMessage, is LocalIntent.CapabilityQuestion, LocalIntent.ListCalls, LocalIntent.CallBack, is LocalIntent.SetAnnounce,
            is LocalIntent.TrustedAdd, is LocalIntent.TrustedRemove, LocalIntent.TrustedList, is LocalIntent.CallHint -> ExecResult(false, "")
        }
    } catch (e: Exception) {
        ExecResult(false, s(R.string.action_failed, e.message ?: e.javaClass.simpleName))
    }

    private fun setAlarm(i: LocalIntent.SetAlarm): ExecResult {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, i.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, i.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        i.label?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
        // Do not trust resolveActivity alone (package visibility / MIUI can hide the clock): just try to launch,
        // first implicitly, then explicitly in the known clock apps (MIUI/HyperOS: com.android.deskclock).
        val errors = ArrayList<String>()
        for (pkg in listOf<String?>(null) + CLOCK_PACKAGES) {
            val attempt = Intent(intent).apply { if (pkg != null) setPackage(pkg) }
            try {
                ctx.startActivity(attempt)
                return ExecResult(true, s(R.string.alarm_set, i.hour, i.minute))
            } catch (e: Exception) {
                if (pkg == null || e !is android.content.ActivityNotFoundException) errors += (pkg ?: "implicit") + ": " + e.javaClass.simpleName + (e.message?.let { " " + it.take(120) } ?: "")
            }
        }
        val detail = errors.joinToString("; ").ifEmpty { "ActivityNotFoundException" }
        // Fallback: open the alarm list so the owner can set it by hand.
        for (pkg in listOf<String?>(null) + CLOCK_PACKAGES) {
            try {
                ctx.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (pkg != null) setPackage(pkg) })
                return ExecResult(false, s(R.string.alarm_fallback_shown, i.hour, i.minute, detail))
            } catch (_: Exception) {}
        }
        return ExecResult(false, s(R.string.alarm_failed_detail, i.hour, i.minute, detail))
    }

    companion object {
        val CLOCK_PACKAGES = listOf("com.android.deskclock", "com.google.android.deskclock", "com.sec.android.app.clockpackage", "com.coloros.alarmclock", "com.oneplus.deskclock")
    }

    private fun openApp(query: String): ExecResult {
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { AppMatcher.App(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.pkg != ctx.packageName }
        // v22: the spoken query itself may name a bank («каспиді аш») — refuse before any resolution.
        val dl = denylist()
        if (dl.matchesQuery(query) || AppMatcher.variants(query).any { dl.matchesQuery(it) }) return ExecResult(false, s(R.string.blocked_banking))

        var pkg: String? = null
        var label: String? = null
        val m = AppMatcher.match(query, apps)
        if (m != null) { pkg = m.pkg; label = m.label }
        if (pkg == null) {
            // Known alias package that MIUI hid from queryIntentActivities.
            for (p in AppMatcher.aliasPackages(query)) {
                if (p == ctx.packageName) continue
                val li = runCatching { pm.getLaunchIntentForPackage(p) }.getOrNull() ?: continue
                pkg = p
                label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrNull() ?: p
                break
            }
        }
        if (pkg == null) {
            val cat = when (AppMatcher.aliasCategory(query)) {
                "camera" -> null
                "gallery" -> Intent.CATEGORY_APP_GALLERY
                "phone" -> null
                "contacts" -> Intent.CATEGORY_APP_CONTACTS
                "sms" -> Intent.CATEGORY_APP_MESSAGING
                "browser" -> Intent.CATEGORY_APP_BROWSER
                "maps" -> Intent.CATEGORY_APP_MAPS
                else -> null
            }
            val ci = when {
                AppMatcher.aliasCategory(query) == "camera" -> Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                AppMatcher.aliasCategory(query) == "phone" -> Intent(Intent.ACTION_DIAL)
                cat != null -> Intent(Intent.ACTION_MAIN).addCategory(cat)
                else -> null
            }
            val ri = ci?.let { runCatching { pm.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull() }
            if (ri != null && ri.activityInfo.packageName != ctx.packageName && ri.activityInfo.packageName != "android") {
                pkg = ri.activityInfo.packageName
                label = runCatching { ri.loadLabel(pm).toString() }.getOrNull() ?: pkg
            }
        }
        if (pkg == null) return ExecResult(false, s(R.string.app_not_found, query))
        // Banking protection is checked on the RESOLVED package + label, before launching anything.
        if (dl.isDenied(pkg, label) || dl.isDenied(pkg, null)) return ExecResult(false, s(R.string.blocked_banking))
        val li = runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()
            ?: pm.getLeanbackLaunchIntentForPackage(pkg)
            ?: return ExecResult(false, s(R.string.app_not_found, query))
        li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        ctx.startActivity(li)
        return ExecResult(true, s(R.string.app_opened, label ?: pkg))
    }

    private fun reminder(i: LocalIntent.Reminder): ExecResult {
        val req = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(i.delayMinutes, TimeUnit.MINUTES)
            .setInputData(workDataOf(ReminderWorker.KEY_TEXT to i.text))
            .build()
        WorkManager.getInstance(ctx).enqueue(req)
        return ExecResult(true, s(R.string.reminder_set, i.delayMinutes, i.text))
    }

    private fun sendSms(i: LocalIntent.DraftSms): ExecResult {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return ExecResult(false, s(R.string.sms_permission))
        }
        val sms = ctx.getSystemService(SmsManager::class.java)
        val parts = sms.divideMessage(i.body)
        sms.sendMultipartTextMessage(i.to, null, parts, null, null)
        return ExecResult(true, s(R.string.sms_sent))
    }

    // ---------------- v21 offline screen control ----------------
    private fun screenBack(): ExecResult {
        val svc = DosCallAssistService.instance ?: return ExecResult(false, s(R.string.screen_a11y_disabled))
        return if (svc.goBack()) ExecResult(true, s(R.string.screen_back_ok)) else ExecResult(false, s(R.string.screen_action_failed))
    }

    private fun screenHome(): ExecResult {
        // v23: try Accessibility first; if it is off or fails, open the Home screen directly so «ватсапты жап» always works.
        val svc = DosCallAssistService.instance
        if (svc != null && runCatching { svc.goHome() }.getOrDefault(false)) return ExecResult(true, s(R.string.screen_home_ok))
        return try {
            ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ExecResult(true, s(R.string.screen_home_ok))
        } catch (e: Exception) {
            ExecResult(false, if (svc == null) s(R.string.screen_a11y_disabled) else s(R.string.screen_action_failed))
        }
    }

    private fun screenRecents(): ExecResult {
        val svc = DosCallAssistService.instance ?: return ExecResult(false, s(R.string.screen_a11y_disabled))
        return if (svc.openRecents()) ExecResult(true, s(R.string.screen_recents_ok)) else ExecResult(false, s(R.string.screen_action_failed))
    }

    private fun screenScroll(down: Boolean): ExecResult {
        val svc = DosCallAssistService.instance ?: return ExecResult(false, s(R.string.screen_a11y_disabled))
        return when (svc.scroll(down, denylist())) {
            is ScreenResult.Ok -> ExecResult(true, s(if (down) R.string.screen_scroll_down_ok else R.string.screen_scroll_up_ok))
            ScreenResult.BlockedBank -> ExecResult(false, s(R.string.screen_blocked_bank))
            ScreenResult.NotFound -> ExecResult(false, s(R.string.screen_not_scrollable))
            else -> ExecResult(false, s(R.string.screen_action_failed))
        }
    }

    private fun readScreen(): ExecResult {
        val svc = DosCallAssistService.instance ?: return ExecResult(false, s(R.string.screen_a11y_disabled))
        return when (val r = svc.readScreen(denylist())) {
            is ScreenResult.Ok -> ExecResult(true, r.text)
            ScreenResult.BlockedBank -> ExecResult(false, s(R.string.screen_blocked_bank))
            ScreenResult.Empty -> ExecResult(false, s(R.string.screen_read_empty))
            else -> ExecResult(false, s(R.string.screen_action_failed))
        }
    }

    private fun screenTap(label: String): ExecResult {
        val svc = DosCallAssistService.instance ?: return ExecResult(false, s(R.string.screen_a11y_disabled))
        return when (val r = svc.tapByLabel(label, denylist())) {
            is ScreenResult.Ok -> ExecResult(true, s(R.string.screen_tap_ok, r.text.ifBlank { label }))
            ScreenResult.BlockedBank -> ExecResult(false, s(R.string.screen_blocked_bank))
            ScreenResult.BlockedPayment -> ExecResult(false, s(R.string.screen_blocked_payment))
            ScreenResult.NotFound -> ExecResult(false, s(R.string.screen_tap_not_found, label))
            else -> ExecResult(false, s(R.string.screen_action_failed))
        }
    }

    /** Opens the dialer pre-filled; the owner still presses the call button. No CALL_PHONE permission. */
    private fun dial(number: String): ExecResult {
        ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return ExecResult(true, s(R.string.call_dialer, number))
    }
}
