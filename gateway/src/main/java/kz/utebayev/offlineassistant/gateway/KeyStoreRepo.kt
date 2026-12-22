package kz.utebayev.offlineassistant.gateway

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** API keys live only in the gateway, encrypted with an Android Keystore master key. Core never sees them. */
class KeyStoreRepo(context: Context) {
    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "gateway_secrets",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun getKey(id: String): String? = prefs.getString("key_" + id, null)?.takeIf { it.isNotBlank() }
    /** "••••a1B2": never the full key. Short keys show only the dots. */
    fun maskedKey(id: String): String? {
        val k = getKey(id) ?: return null
        return if (k.length >= 12) "••••" + k.takeLast(4) else "••••"
    }
    fun hasKey(id: String): Boolean = getKey(id) != null
    fun setKey(id: String, value: String) { prefs.edit().putString("key_" + id, value.trim()).apply() }
    fun clearKey(id: String) { prefs.edit().remove("key_" + id).apply() }
    fun getModel(id: String): String? = prefs.getString("model_" + id, null)?.takeIf { it.isNotBlank() }
    fun setModel(id: String, value: String) { prefs.edit().putString("model_" + id, value.trim()).apply() }
}
