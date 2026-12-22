package kz.utebayev.offlineassistant.core.voice

import android.content.Context
import java.io.File

/** «Менің сөздігім» in core's private storage (filesDir/corrections.json). Written only after the owner's «Иә» or his own import. */
class CorrectionStore(ctx: Context) {
    private val file = File(ctx.applicationContext.filesDir, "corrections.json")

    fun all(): List<CorrectionPair> = synchronized(lock) {
        cache?.let { return it }
        val list = runCatching { if (file.isFile) CorrectionEngine.fromJson(file.readText()) else emptyList() }.getOrDefault(emptyList())
        cache = list
        list
    }

    /** Same heard text again replaces the old pair (newest wins). */
    fun add(p: CorrectionPair): Boolean = synchronized(lock) {
        if (!CorrectionEngine.valid(p.heard, p.correct)) return false
        val key = CorrectionEngine.norm(p.heard)
        val list = all().filter { CorrectionEngine.norm(it.heard) != key } + p
        write(list.takeLast(CorrectionEngine.MAX_PAIRS)); true
    }

    fun delete(heard: String) = synchronized(lock) {
        val key = CorrectionEngine.norm(heard)
        write(all().filter { CorrectionEngine.norm(it.heard) != key })
    }

    /** Import merges: imported pairs win over the same heard text. Returns how many were taken. */
    fun importJson(json: String): Int = synchronized(lock) {
        val incoming = CorrectionEngine.fromJson(json)
        val keys = incoming.map { CorrectionEngine.norm(it.heard) }.toSet()
        write((all().filter { CorrectionEngine.norm(it.heard) !in keys } + incoming).takeLast(CorrectionEngine.MAX_PAIRS))
        incoming.size
    }

    fun exportJson(): String = CorrectionEngine.toJson(all())

    private fun write(list: List<CorrectionPair>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(CorrectionEngine.toJson(list))
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
        cache = list
        version++
    }

    companion object {
        private val lock = Any()
        @Volatile private var cache: List<CorrectionPair>? = null
        /** Bumped on every change (vocabulary / prompt caches key on it). */
        @Volatile var version = 0; private set
    }
}
