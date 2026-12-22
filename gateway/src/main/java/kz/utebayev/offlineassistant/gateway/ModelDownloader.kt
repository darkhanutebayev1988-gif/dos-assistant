package kz.utebayev.offlineassistant.gateway

import android.content.Context
import kz.utebayev.offlineassistant.ipc.IpcContract
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Downloads a model from the pinned catalog only, over HTTPS, and keeps it only if its SHA-256 matches. */
class ModelDownloader(private val ctx: Context) {
    fun dir(): File = File(ctx.filesDir, "models").also { it.mkdirs() }
    fun fileFor(id: String): File = File(dir(), IpcContract.fileNameFor(id))

    fun isVerified(id: String): Boolean {
        if (!IpcContract.isKnownModel(id)) return false
        val f = fileFor(id)
        if (!f.isFile || f.length() != IpcContract.bytesFor(id)) return false
        // Hashing 1 GB takes a while: remember the verified (size, mtime) so the provider doesn't re-hash every read.
        val mark = File(dir(), IpcContract.fileNameFor(id) + ".ok")
        val stamp = f.length().toString() + ":" + f.lastModified()
        if (mark.isFile && mark.readText() == stamp) return true
        val ok = sha256(f) == IpcContract.shaFor(id)
        if (ok) mark.writeText(stamp)
        return ok
    }

    /** Returns the verified sha256. [progress] gets (done, total). */
    fun download(id: String, progress: (Long, Long) -> Unit): String {
        require(IpcContract.isKnownModel(id)) { "unknown model" }
        val expected = IpcContract.shaFor(id)
        val total = IpcContract.bytesFor(id)
        if (isVerified(id)) { progress(total, total); return expected }
        val url = URL(IpcContract.urlFor(id))
        val tmp = File(dir(), id + ".part")
        // Resume a large interrupted download: re-hash what is already on disk, then ask for the rest (HTTP Range).
        val md = MessageDigest.getInstance("SHA-256")
        var have = if (tmp.isFile && tmp.length() in 1 until total) tmp.length() else { tmp.delete(); 0L }
        if (have > 0) tmp.inputStream().use { s -> val b = ByteArray(64 * 1024); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
        val conn = url.openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            if (have > 0) conn.setRequestProperty("Range", "bytes=" + have + "-")
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP " + code)
            if (conn.url.protocol != "https") throw IOException("redirected to non-https")
            if (have > 0 && code != 206) { have = 0L; md.reset() } // server ignored Range: start over
            var done = have
            var lastReport = 0L
            conn.inputStream.use { input ->
                java.io.FileOutputStream(tmp, have > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        done += n
                        if (done > total + 1024) throw IOException("file larger than expected")
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                        if (done - lastReport > 1_000_000) { lastReport = done; progress(done, total) }
                    }
                }
            }
            val got = md.digest().joinToString("") { "%02x".format(it) }
            if (got != expected || done != total) {
                tmp.delete()
                throw IOException("SHA-256 mismatch, file rejected")
            }
            val dest = fileFor(id)
            dest.delete()
            if (!tmp.renameTo(dest)) throw IOException("cannot store model")
            progress(total, total)
            return got
        } finally {
            conn.disconnect()
            // Keep a partial file (for resume) only for the large LLM; small zips just restart.
            if (tmp.exists() && !fileFor(id).exists() && id != IpcContract.LLM_ID) tmp.delete()
        }
    }

    companion object {
        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s -> val b = ByteArray(64 * 1024); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
