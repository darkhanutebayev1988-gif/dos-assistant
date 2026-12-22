package kz.utebayev.offlineassistant.core.voice

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class ModelRejected(msg: String) : IOException(msg)

/**
 * Pure-JVM installer (unit-tested). Copies the stream to a temp file while hashing, accepts it only if the
 * SHA-256 equals a pinned catalog hash, then unzips with zip-slip protection into root/<model id>.
 */
class ModelInstaller(private val root: File, private val tmpDir: File) {

    fun installedDir(m: SpeechModel): File = File(root, m.id)
    private fun marker(m: SpeechModel) = File(installedDir(m), ".verified")

    fun isInstalled(m: SpeechModel): Boolean = marker(m).isFile && marker(m).readText().trim() == m.sha256

    /** The folder Vosk's Model(path) needs (the zip's single top-level folder). */
    fun modelPath(m: SpeechModel): File = File(installedDir(m), m.dirName)

    /** [expected] null = accept any catalog model (manual file import). Returns the installed model. */
    fun install(input: InputStream, expected: SpeechModel?, progress: (Long) -> Unit = {}): SpeechModel {
        tmpDir.mkdirs()
        val tmp = File.createTempFile("model", ".zip", tmpDir)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            val cap = (expected?.bytes ?: ModelCatalog.all.maxOf { it.bytes }) + 1024
            var n = 0L
            input.use { inp ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = inp.read(buf); if (r < 0) break
                        n += r
                        if (n > cap) throw ModelRejected("too_large")
                        md.update(buf, 0, r); out.write(buf, 0, r); progress(n)
                    }
                }
            }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            val m = if (expected != null) expected.takeIf { it.sha256 == sha } else ModelCatalog.bySha(sha)
            if (m == null) throw ModelRejected("sha_mismatch")
            val staging = File(root, m.id + ".staging")
            staging.deleteRecursively(); staging.mkdirs()
            unzipSafely(tmp, staging, m.dirName)
            if (!File(staging, m.dirName).isDirectory) throw ModelRejected("bad_layout")
            File(staging, ".verified").writeText(sha)
            val dest = installedDir(m)
            dest.deleteRecursively()
            if (!staging.renameTo(dest)) throw IOException("rename failed")
            return m
        } finally { tmp.delete() }
    }

    fun delete(m: SpeechModel) { installedDir(m).deleteRecursively() }

    companion object {
        /** Rejects absolute paths, "..", and anything outside [requiredTop]/. */
        fun safeEntryPath(name: String, requiredTop: String): String? {
            val n = name.replace('\\', '/')
            if (n.startsWith("/") || n.contains('\u0000')) return null
            val parts = n.split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty() || parts.any { it == ".." || it == "." }) return null
            if (parts[0] != requiredTop) return null
            return parts.joinToString("/")
        }

        fun unzipSafely(zip: File, dest: File, requiredTop: String) {
            val canonRoot = dest.canonicalFile
            var total = 0L
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                while (true) {
                    // Android's own SafeZipPathValidator may throw first; both paths end as a rejection.
                    val e = try { z.nextEntry } catch (x: java.util.zip.ZipException) { throw ModelRejected("unsafe_entry") } ?: break
                    val rel = safeEntryPath(e.name, requiredTop) ?: throw ModelRejected("unsafe_entry")
                    val out = File(canonRoot, rel).canonicalFile
                    if (!out.path.startsWith(canonRoot.path + File.separator)) throw ModelRejected("unsafe_entry")
                    if (e.isDirectory) { out.mkdirs(); continue }
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val r = z.read(buf); if (r < 0) break
                            total += r
                            if (total > 400L * 1024 * 1024) throw ModelRejected("too_large")
                            o.write(buf, 0, r)
                        }
                    }
                }
            }
        }
    }
}
