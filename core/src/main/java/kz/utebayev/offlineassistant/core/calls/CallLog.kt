package kz.utebayev.offlineassistant.core.calls

import android.content.Context
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract

enum class CallType { MISSED, INCOMING, OUTGOING, REJECTED, OTHER }

/** One call-log row. Stays on the phone: never sent to the online AI, never written to the audit log. */
data class CallEntry(val number: String, val name: String?, val timeMs: Long, val type: CallType)

object CallLogFormat {
    /** The last [n] calls, missed ones first, each group newest first. */
    fun recent(all: List<CallEntry>, n: Int = 5): List<CallEntry> =
        all.sortedByDescending { it.timeMs }.take(n)
            .sortedWith(compareBy<CallEntry> { if (it.type == CallType.MISSED) 0 else 1 }.thenByDescending { it.timeMs })

    /** The most recent person who called the owner (incoming, missed or rejected; not outgoing). */
    fun lastCaller(all: List<CallEntry>): CallEntry? =
        all.filter { it.type in setOf(CallType.MISSED, CallType.INCOMING, CallType.REJECTED) && it.number.isNotBlank() }.maxByOrNull { it.timeMs }

    /** CallLog.Calls.TYPE: 1 incoming, 2 outgoing, 3 missed, 5 rejected, 6 blocked. */
    fun typeOf(t: Int): CallType = when (t) { 1 -> CallType.INCOMING; 2 -> CallType.OUTGOING; 3 -> CallType.MISSED; 5, 6 -> CallType.REJECTED; else -> CallType.OTHER }
}

object CallLogReader {
    /** Needs READ_CALL_LOG; names from READ_CONTACTS when [contacts] is granted. */
    fun read(ctx: Context, limit: Int, contacts: Boolean): List<CallEntry> {
        val out = ArrayList<CallEntry>()
        val cols = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE, CallLog.Calls.TYPE)
        ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, cols, null, null, CallLog.Calls.DATE + " DESC")?.use { c ->
            while (out.size < limit && c.moveToNext()) {
                val num = c.getString(0).orEmpty()
                var name = c.getString(1)?.takeIf { it.isNotBlank() }
                if (name == null && contacts && num.isNotBlank()) name = lookup(ctx, num)
                out += CallEntry(num, name, c.getLong(2), CallLogFormat.typeOf(c.getInt(3)))
            }
        }
        return out
    }

    private fun lookup(ctx: Context, num: String): String? = runCatching {
        ctx.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(num)),
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
}
