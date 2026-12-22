package kz.utebayev.offlineassistant.core.contacts

import android.content.Context
import android.provider.ContactsContract
import org.json.JSONArray
import org.json.JSONObject

/** Trusted contacts in the app's private SharedPreferences (JSON). */
class TrustedStore(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("trusted_contacts", Context.MODE_PRIVATE)

    fun all(): List<TrustedContact> {
        val raw = prefs.getString("list", null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { k ->
                val o = a.getJSONObject(k)
                val nums = o.optJSONArray("numbers")
                TrustedContact(o.getLong("id"), o.optString("lookup").takeIf { it.isNotEmpty() }, o.optString("name"),
                    if (nums == null) emptyList() else (0 until nums.length()).map { nums.getString(it) })
            }
        }.getOrDefault(emptyList())
    }

    private fun save(list: List<TrustedContact>) {
        val a = JSONArray()
        for (t in list) a.put(JSONObject().put("id", t.contactId).put("lookup", t.lookupKey ?: "").put("name", t.name).put("numbers", JSONArray(t.numbers)))
        prefs.edit().putString("list", a.toString()).commit()
    }

    fun contains(c: TrustedContact): Boolean = TrustedRules.isTrusted(all(), c.contactId, c.lookupKey)

    /** Returns false if it was already there. */
    fun add(c: TrustedContact): Boolean {
        val list = all()
        if (TrustedRules.isTrusted(list, c.contactId, c.lookupKey)) return false
        save(list + c); return true
    }

    fun remove(c: TrustedContact): Boolean {
        val list = all()
        val keep = list.filterNot { (it.contactId == c.contactId) || (c.lookupKey != null && it.lookupKey == c.lookupKey) }
        if (keep.size == list.size) return false
        save(keep); return true
    }

    companion object {
        /** Reads id, lookup key, name and numbers of one contact. Null if it no longer exists. */
        fun readContact(ctx: Context, contactId: Long, fallbackName: String? = null): TrustedContact? {
            var id = contactId; var key: String? = null; var name: String? = fallbackName
            runCatching {
                ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                    ContactsContract.Contacts._ID + "=?", arrayOf(contactId.toString()), null)?.use { c ->
                    if (c.moveToFirst()) { id = c.getLong(0); key = c.getString(1); name = c.getString(2) ?: name }
                }
            }
            val nums = ArrayList<String>()
            runCatching {
                ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID + "=?", arrayOf(id.toString()), null)?.use { c ->
                    while (c.moveToNext()) c.getString(0)?.let { TrustedRules.normNumber(it) }?.takeIf { it.length >= 7 }?.let { if (it !in nums) nums += it }
                }
            }
            val n = name ?: return null
            return TrustedContact(id, key, n, nums)
        }

        fun lookupKeyOf(ctx: Context, contactId: Long): String? = runCatching {
            ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.LOOKUP_KEY),
                ContactsContract.Contacts._ID + "=?", arrayOf(contactId.toString()), null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()

        /** Every (contact id, phone number) pair, for matching a dialled number to its contact. */
        fun phoneOwners(ctx: Context): List<Pair<Long, String>> {
            val out = ArrayList<Pair<Long, String>>()
            runCatching {
                ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                    while (c.moveToNext()) c.getString(1)?.let { out += c.getLong(0) to it }
                }
            }
            return out
        }

        fun isKeyguardLocked(ctx: Context): Boolean = runCatching {
            (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
        }.getOrDefault(true)
    }
}
