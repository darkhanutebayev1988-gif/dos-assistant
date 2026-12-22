package kz.utebayev.offlineassistant.core.llm

import android.content.Context
import android.net.Uri
import kz.utebayev.offlineassistant.core.voice.ModelRejected
import kz.utebayev.offlineassistant.ipc.IpcContract
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** The pinned LLM in core's private storage (filesDir/llm). Installed only from the gateway or a picked file, after SHA-256 check. */
class LlmModelStore(private val ctx: Context) {
    private val dir get() = File(ctx.filesDir, "llm").also { it.mkdirs() }
    val file: File get() = File(dir, IpcContract.LLM_FILE)
    private val marker get() = File(dir, ".verified")

    fun isInstalled(): Boolean = file.isFile && file.length() == IpcContract.LLM_BYTES &&
        marker.isFile && marker.readText().trim() == IpcContract.LLM_SHA256

    fun importFromGateway(progress: (Long) -> Unit): Unit {
        val uri = Uri.parse("content://" + IpcContract.MODELS_AUTHORITY + "/" + IpcContract.LLM_ID)
        install(ctx.contentResolver.openInputStream(uri) ?: throw ModelRejected("no_stream"), progress)
    }

    fun importFromFile(uri: Uri, progress: (Long) -> Unit) =
        install(ctx.contentResolver.openInputStream(uri) ?: throw ModelRejected("no_stream"), progress)

    fun install(input: InputStream, progress: (Long) -> Unit) {
        val tmp = File(dir, "incoming.part")
        try {
            val sha = copyHashing(input, tmp, IpcContract.LLM_BYTES, progress)
            if (sha != IpcContract.LLM_SHA256 || tmp.length() != IpcContract.LLM_BYTES) throw ModelRejected("sha_mismatch")
            LlmEngine.release()
            marker.delete(); file.delete()
            if (!tmp.renameTo(file)) throw ModelRejected("rename_failed")
            marker.writeText(sha)
        } finally { tmp.delete() }
    }

    fun delete() { LlmEngine.release(); marker.delete(); file.delete() }

    companion object {
        fun copyHashing(input: InputStream, dest: File, cap: Long, progress: (Long) -> Unit): String {
            val md = MessageDigest.getInstance("SHA-256")
            var n = 0L; var last = 0L
            input.use { inp -> dest.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val r = inp.read(buf); if (r < 0) break
                    n += r
                    if (n > cap) throw ModelRejected("too_large")
                    md.update(buf, 0, r); out.write(buf, 0, r)
                    if (n - last > 8_000_000) { last = n; progress(n) }
                }
            } }
            progress(n)
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
