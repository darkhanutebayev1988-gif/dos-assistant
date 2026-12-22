package kz.utebayev.offlineassistant.core.gateway

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kz.utebayev.offlineassistant.core.policy.ApprovedRequest
import kz.utebayev.offlineassistant.core.policy.CloudData
import kz.utebayev.offlineassistant.ipc.IGatewayCallback
import kz.utebayev.offlineassistant.ipc.IGatewayService
import kz.utebayev.offlineassistant.ipc.IModelCallback
import kz.utebayev.offlineassistant.ipc.IpcContract
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val CLOUD_TIMEOUT_MS = 20_000L

/** The online AI did not answer in time (distinct from a missing gateway). */
class CloudTimeout : Exception("cloud timeout")

class GatewayUnavailable : Exception("gateway unavailable")
class GatewayError(msg: String) : Exception(msg)

/** Core's only link to the network: an IPC call to the separate gateway app. Core itself has no INTERNET. */
class GatewayClient(private val ctx: Context) {

    private suspend fun <T> withService(block: suspend (IGatewayService) -> T): T = try {
        bindAndRun(block)
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
        throw GatewayUnavailable()
    } catch (e: SecurityException) {
        throw GatewayError("gateway refused the connection: " + (e.message ?: ""))
    } catch (e: android.os.RemoteException) {
        throw GatewayUnavailable()
    }

    private suspend fun <T> bindAndRun(block: suspend (IGatewayService) -> T): T {
        val intent = Intent(IpcContract.ACTION_BIND).setPackage(IpcContract.GATEWAY_PACKAGE)
        var connection: ServiceConnection? = null
        try {
            val service = withTimeout(15_000) {
                suspendCancellableCoroutine<IGatewayService> { cont ->
                    val conn = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                            if (cont.isActive) cont.resume(IGatewayService.Stub.asInterface(binder))
                        }
                        override fun onServiceDisconnected(name: ComponentName?) {}
                        override fun onNullBinding(name: ComponentName?) {
                            if (cont.isActive) cont.resumeWithException(GatewayUnavailable())
                        }
                    }
                    connection = conn
                    val ok = try { ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE) } catch (_: SecurityException) { false }
                    if (!ok && cont.isActive) cont.resumeWithException(GatewayUnavailable())
                }
            }
            return block(service)
        } finally {
            connection?.let { runCatching { ctx.unbindService(it) } }
        }
    }

    suspend fun apiVersion(): Int = withService { it.apiVersion() }

    /** Asks the gateway to download a pinned model. Returns the sha256 the gateway verified. Core re-verifies on import. */
    suspend fun downloadModel(modelId: String, onProgress: (Long, Long) -> Unit): String = withService { svc ->
        if (svc.apiVersion() < 2) throw GatewayError("gateway_too_old")
        withTimeout(30 * 60_000L) {
            suspendCancellableCoroutine { cont ->
                svc.downloadModel(modelId, object : IModelCallback.Stub() {
                    override fun onProgress(id: String?, done: Long, total: Long) { onProgress(done, total) }
                    override fun onReady(id: String?, sha256: String?) { if (cont.isActive) cont.resume(sha256.orEmpty()) }
                    override fun onError(id: String?, message: String?) { if (cont.isActive) cont.resumeWithException(GatewayError(message ?: "error")) }
                })
            }
        }
    }

    suspend fun configuredProviders(): List<String> = withService { it.configuredProviders()?.toList() ?: emptyList() }

    suspend fun complete(req: ApprovedRequest): CloudData = withService { svc ->
        try { withTimeout(CLOUD_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                svc.complete(req.preview.requestId, req.preview.providerId, req.textToSend, object : IGatewayCallback.Stub() {
                    override fun onResult(requestId: String?, text: String?) {
                        if (cont.isActive) cont.resume(CloudData(req.preview.providerId, text.orEmpty()))
                    }
                    override fun onError(requestId: String?, message: String?) {
                        if (cont.isActive) cont.resumeWithException(GatewayError(message ?: "error"))
                    }
                })
            }
        } } catch (e: kotlinx.coroutines.TimeoutCancellationException) { throw CloudTimeout() }
    }
}
