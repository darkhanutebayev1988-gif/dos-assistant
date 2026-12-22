package kz.utebayev.offlineassistant.core.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract

/**
 * WhatsApp call through the contact's own WhatsApp data row (needs READ_CONTACTS only, no accessibility, no screen taps).
 * ACTION_VIEW on content://com.android.contacts/data/<row id> with WhatsApp's voip/video mime type starts the call.
 */
object WhatsAppCaller {
    const val MIME_VOICE = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
    const val MIME_VIDEO = "vnd.android.cursor.item/vnd.com.whatsapp.video.call"
    private val PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    /** (contact id, display name) of every contact. */
    fun contacts(ctx: Context): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use { c ->
            while (c.moveToNext()) { val n = c.getString(1); if (!n.isNullOrBlank()) out += c.getLong(0) to n }
        }
        return out
    }

    /**
     * Names of every contact plus every WhatsApp row (voip/video call mimetypes, and raw contacts of the com.whatsapp account).
     * A contact can appear several times under different names; the matcher keeps the best one per contact id.
     */
    fun allNames(ctx: Context): List<Pair<Long, String>> {
        val out = ArrayList(contacts(ctx))
        runCatching {
            ctx.contentResolver.query(ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data.CONTACT_ID, ContactsContract.Data.DISPLAY_NAME_PRIMARY),
                ContactsContract.Data.MIMETYPE + " LIKE 'vnd.android.cursor.item/vnd.com.whatsapp.%'", null, null)?.use { c ->
                while (c.moveToNext()) { val n = c.getString(1); if (!n.isNullOrBlank()) out += c.getLong(0) to n }
            }
        }
        runCatching {
            ctx.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts.CONTACT_ID, ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY),
                ContactsContract.RawContacts.ACCOUNT_TYPE + "=?", arrayOf("com.whatsapp"), null)?.use { c ->
                while (c.moveToNext()) { val n = c.getString(1); if (!n.isNullOrBlank()) out += c.getLong(0) to n }
            }
        }
        return out
    }

    const val MIME_PROFILE = "vnd.android.cursor.item/vnd.com.whatsapp.profile"

    /** Every WhatsApp data row mime type of a contact, for the Журнал (diagnostics only). */
    fun mimes(ctx: Context, contactId: Long): List<String> {
        val out = ArrayList<String>()
        runCatching {
            ctx.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.MIMETYPE),
                ContactsContract.Data.CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + " LIKE 'vnd.android.cursor.item/vnd.com.whatsapp.%'",
                arrayOf(contactId.toString()), null)?.use { c -> while (c.moveToNext()) c.getString(0)?.let { out += it.substringAfterLast('.') } }
        }
        return out
    }

    private fun row(ctx: Context, contactId: Long, mime: String): Long? {
        ctx.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data._ID),
            ContactsContract.Data.MIMETYPE + "=? AND " + ContactsContract.Data.CONTACT_ID + "=?",
            arrayOf(mime, contactId.toString()), null)?.use { c -> if (c.moveToFirst()) return c.getLong(0) }
        return null
    }

    /** Call row for the requested kind; if missing, the other kind (a voice row can still place the call). */
    fun findRow(ctx: Context, contactId: Long, video: Boolean): Pair<Long, Boolean>? {
        row(ctx, contactId, if (video) MIME_VIDEO else MIME_VOICE)?.let { return it to video }
        row(ctx, contactId, if (video) MIME_VOICE else MIME_VIDEO)?.let { return it to !video }
        return null
    }

    fun findProfile(ctx: Context, contactId: Long): Long? = row(ctx, contactId, MIME_PROFILE)

    fun phone(ctx: Context, contactId: Long): String? {
        ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?", arrayOf(contactId.toString()), null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)?.takeIf { it.any { ch -> ch.isDigit() } }
        }
        return null
    }

    /** Digits in international form without '+': KZ/RU default +7 (8XXXXXXXXXX -> 7XXXXXXXXXX, 10 digits -> 7 + digits). */
    fun e164Digits(raw: String): String? {
        val plus = raw.trim().startsWith("+")
        var d = raw.filter { it.isDigit() }
        if (d.length < 7) return null
        if (!plus) {
            if (d.length == 11 && d.startsWith("8")) d = "7" + d.substring(1)
            else if (d.length == 10) d = "7" + d
        }
        return d
    }

    class Attempt(val step: String, val ok: Boolean, val detail: String)
    class Result(val outcome: kz.utebayev.offlineassistant.core.contacts.WaPlan.Outcome, val attempts: List<Attempt>, val permissionDeniedOnCallRow: Boolean)

    /** All WhatsApp call rows of the contact (voip and video), requested kind first. */
    fun callRows(ctx: Context, contactId: Long, video: Boolean): List<Pair<Long, Boolean>> {
        val out = ArrayList<Pair<Long, Boolean>>()
        val order = if (video) listOf(true, false) else listOf(false, true)
        for (v in order) row(ctx, contactId, if (v) MIME_VIDEO else MIME_VOICE)?.let { out += it to v }
        return out
    }

    private fun launch(appCtx: Context, step: String, intent: Intent, log: MutableList<Attempt>): Pair<Boolean, String> {
        // Prefer a real Activity (also one that is only paused while the biometric prompt closes); never add NEW_TASK to an Activity launch.
        val act = Foreground.lastActivity()
        val from = act ?: appCtx
        if (act == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            from.startActivity(intent)
            log += Attempt(step, true, if (act != null) "activity" else "app_context")
            true to ""
        } catch (e: Exception) {
            log += Attempt(step, false, kz.utebayev.offlineassistant.core.contacts.WaPlan.shortError(e.javaClass.simpleName, e.message))
            false to e.javaClass.simpleName
        }
    }

    /**
     * Runs the plan from WaPlan.steps in order and stops at the first startActivity that returns without an exception.
     * Success is reported only in that case; the outcome says which screen was opened.
     */
    class Plan(val steps: List<kz.utebayev.offlineassistant.core.contacts.WaPlan.Step>, val videoOf: Map<String, Boolean>, val notes: List<Attempt>)

    fun plan(ctx: Context, contactId: Long, video: Boolean, digits: String?, skipCallRows: Boolean): Plan {
        val notes = ArrayList<Attempt>()
        val calls = runCatching { callRows(ctx, contactId, video) }.getOrDefault(emptyList())
        val chat = runCatching { findProfile(ctx, contactId) }.getOrNull()
        if (calls.isEmpty()) notes += Attempt("call_rows", false, "none")
        if (chat == null) notes += Attempt("chat_row", false, "none")
        if (digits == null) notes += Attempt("phone", false, "none")
        return Plan(kz.utebayev.offlineassistant.core.contacts.WaPlan.steps(calls.map { it.first.toString() }, chat?.toString(), digits, skipCallRows),
            calls.associate { it.first.toString() to it.second }, notes)
    }

    /** Launches one step. Returns (ok, exception class). */
    fun launchStep(ctx: Context, st: kz.utebayev.offlineassistant.core.contacts.WaPlan.Step, videoOf: Map<String, Boolean>, log: MutableList<Attempt>): Pair<Boolean, String> {
        val id = st.target.toLongOrNull() ?: 0L
        val intent = when (st.kind) {
            kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CALL_ROW -> Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.android.contacts/data/" + id),
                if (videoOf[st.target] == true) MIME_VIDEO else MIME_VOICE)
            kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CHAT_ROW -> Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.android.contacts/data/" + id), MIME_PROFILE)
            kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.WAME -> Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + st.target))
            kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.API -> Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + st.target))
            kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.SCHEME -> Intent(Intent.ACTION_VIEW, Uri.parse("whatsapp://send?phone=" + st.target))
        }
        if (st.pkg != null) intent.setPackage(st.pkg)
        if (st.grant) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (st.kind == kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.API || st.kind == kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.SCHEME)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launch(ctx, st.label, intent, log)
    }

    /** Phone numbers of the contact: (raw number, true if its raw contact also has a WhatsApp row). */
    fun numbers(ctx: Context, contactId: Long): List<Pair<String, Boolean>> {
        val waRaw = HashSet<Long>()
        runCatching {
            ctx.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.RAW_CONTACT_ID),
                ContactsContract.Data.CONTACT_ID + "=? AND " + ContactsContract.Data.MIMETYPE + " LIKE 'vnd.android.cursor.item/vnd.com.whatsapp.%'",
                arrayOf(contactId.toString()), null)?.use { c -> while (c.moveToNext()) waRaw += c.getLong(0) }
        }
        val out = ArrayList<Pair<String, Boolean>>()
        runCatching {
            ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID),
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?", arrayOf(contactId.toString()), null)?.use { c ->
                while (c.moveToNext()) c.getString(0)?.let { out += it to (c.getLong(1) in waRaw) }
            }
        }
        return out
    }

    fun run(ctx: Context, contactId: Long, video: Boolean, digits: String?, skipCallRows: Boolean): Result {
        val plan = kz.utebayev.offlineassistant.core.contacts.WaPlan
        val log = ArrayList<Attempt>()
        val calls = runCatching { callRows(ctx, contactId, video) }.getOrDefault(emptyList())
        val videoOf = calls.associate { it.first.toString() to it.second }
        val chat = runCatching { findProfile(ctx, contactId) }.getOrNull()
        if (calls.isEmpty()) log += Attempt("call_rows", false, "none")
        if (chat == null) log += Attempt("chat_row", false, "none")
        if (digits == null) log += Attempt("phone", false, "none")
        var denied = false
        for (st in plan.steps(calls.map { it.first.toString() }, chat?.toString(), digits, skipCallRows)) {
            val id = st.target.toLongOrNull() ?: 0L
            val intent = when (st.kind) {
                kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CALL_ROW -> Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.android.contacts/data/" + id),
                    if (videoOf[st.target] == true) MIME_VIDEO else MIME_VOICE)
                kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CHAT_ROW -> Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.android.contacts/data/" + id), MIME_PROFILE)
                kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.WAME -> Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + st.target))
                kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.API -> Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + st.target))
                kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.SCHEME -> Intent(Intent.ACTION_VIEW, Uri.parse("whatsapp://send?phone=" + st.target))
            }
            if (st.pkg != null) intent.setPackage(st.pkg)
            if (st.grant) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (st.kind == kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.API || st.kind == kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.SCHEME)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val (ok, cls) = launch(ctx, st.label, intent, log)
            if (ok) return Result(plan.outcome(st), log, denied)
            if (st.kind == kz.utebayev.offlineassistant.core.contacts.WaPlan.Kind.CALL_ROW && cls == "SecurityException") denied = true
        }
        return Result(kz.utebayev.offlineassistant.core.contacts.WaPlan.Outcome.NONE, log, denied)
    }
}
