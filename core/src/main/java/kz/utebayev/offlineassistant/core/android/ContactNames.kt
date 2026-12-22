package kz.utebayev.offlineassistant.core.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/** Reads contact display names locally so the anonymizer can hide them. Nothing is stored or sent. */
object ContactNames {
    fun load(ctx: Context, limit: Int = 5000): List<String> {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val out = mutableListOf<String>()
        ctx.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null,
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) c.getString(0)?.let { out += it }
        }
        return out
    }
}
