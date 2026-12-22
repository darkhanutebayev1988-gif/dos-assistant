package kz.utebayev.offlineassistant.core.voice

import android.content.Context
import android.net.Uri
import kz.utebayev.offlineassistant.ipc.IpcContract
import java.io.File

/** Android side of model installation: from the gateway's signature-protected provider, or a file the owner picked. */
class ModelStore(private val ctx: Context) {
    val installer = ModelInstaller(File(ctx.filesDir, "vosk"), File(ctx.cacheDir, "vosk-tmp"))

    fun isInstalled(m: SpeechModel) = installer.isInstalled(m)
    fun path(m: SpeechModel): File = installer.modelPath(m)

    /** Reads the gateway's verified zip and re-verifies the pinned SHA-256 in core before unzipping. */
    fun importFromGateway(m: SpeechModel, progress: (Long) -> Unit): SpeechModel {
        val uri = Uri.parse("content://" + IpcContract.MODELS_AUTHORITY + "/" + m.id)
        val input = ctx.contentResolver.openInputStream(uri) ?: throw ModelRejected("no_stream")
        return installer.install(input, m, progress)
    }

    /** Manual fallback (no gateway): any file is accepted only if its SHA-256 equals a pinned catalog hash. */
    fun importFromFile(uri: Uri, progress: (Long) -> Unit): SpeechModel {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw ModelRejected("no_stream")
        return installer.install(input, null, progress)
    }
}
