package kz.utebayev.offlineassistant.gateway

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import kz.utebayev.offlineassistant.ipc.IGatewayCallback
import kz.utebayev.offlineassistant.ipc.IGatewayService
import kz.utebayev.offlineassistant.ipc.IModelCallback
import kz.utebayev.offlineassistant.ipc.IpcContract
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Bound service used by the offline core. It can only forward text to a cloud AI and return text.
 * It has no access to SMS, calls, contacts or any other phone capability.
 */
class GatewayService : Service() {
    // Lazy: EncryptedSharedPreferences/Keystore init is slow and must not run on the main thread in onCreate
    // (it caused a service-start ANR on a slow device). Model downloads never touch the keys at all.
    private val keys: KeyStoreRepo by lazy { KeyStoreRepo(this) }
    private val executor: ExecutorService = Executors.newFixedThreadPool(2)

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private val binder = object : IGatewayService.Stub() {
        override fun apiVersion(): Int {
            enforceCaller()
            return IpcContract.API_VERSION
        }

        override fun configuredProviders(): List<String> {
            enforceCaller()
            return ProviderRegistry.all.filter { keys.hasKey(it.id) }.map { it.id }
        }

        override fun downloadModel(modelId: String?, callback: IModelCallback?) {
            enforceCaller()
            val cb = callback ?: return
            val id = modelId.orEmpty()
            if (!IpcContract.isKnownModel(id)) { cb.onError(id, "unknown model"); return }
            executor.execute {
                try {
                    val sha = ModelDownloader(this@GatewayService).download(id) { done, total -> runCatching { cb.onProgress(id, done, total) } }
                    cb.onReady(id, sha)
                } catch (e: Exception) {
                    runCatching { cb.onError(id, (e.message ?: e.javaClass.simpleName).take(200)) }
                }
            }
        }

        override fun complete(requestId: String?, providerId: String?, sanitizedPrompt: String?, callback: IGatewayCallback?) {
            enforceCaller()
            val cb = callback ?: return
            val rid = requestId.orEmpty()
            val provider = ProviderRegistry.byId(providerId)
            val prompt = sanitizedPrompt.orEmpty()
            if (provider == null) { cb.onError(rid, "unknown provider"); return }
            if (prompt.isBlank() || prompt.length > IpcContract.MAX_PROMPT_CHARS) { cb.onError(rid, "invalid prompt"); return }
            val key = keys.getKey(provider.id)
            if (key == null) { cb.onError(rid, "no API key for " + provider.displayName); return }
            val model = ProviderRegistry.safeModel(provider, keys.getModel(provider.id))
            executor.execute {
                try {
                    val text = provider.complete(key, model, prompt).take(IpcContract.MAX_REPLY_CHARS)
                    cb.onResult(rid, text)
                } catch (e: Exception) {
                    runCatching { cb.onError(rid, (e.message ?: e.javaClass.simpleName).take(300)) }
                }
            }
        }
    }

    /** Defence in depth on top of the signature permission: only the core app, signed with our key. */
    private fun enforceCaller() {
        val pkgs = packageManager.getPackagesForUid(Binder.getCallingUid())?.toList().orEmpty()
        val sameSigner = runCatching {
            packageManager.checkSignatures(IpcContract.CORE_PACKAGE, packageName) == PackageManager.SIGNATURE_MATCH
        }.getOrDefault(false)
        if (IpcContract.CORE_PACKAGE !in pkgs || !sameSigner) throw SecurityException("caller not allowed")
    }
}
