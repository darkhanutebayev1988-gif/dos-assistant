package kz.utebayev.offlineassistant.core.llm

import android.content.Context
import java.io.File

/**
 * Fully offline local model. Loaded once (the instruction prefix stays in the KV cache), then every call
 * evaluates only the owner's sentence and decodes grammar-constrained JSON. Output is untrusted DATA for
 * LlmIntentValidator; nothing here can act on the phone.
 */
object LlmEngine {
    data class Run(val json: String, val ms: Long)

    private var handle = 0L
    private var prompt: String? = null
    private var grammar: String? = null
    private val lock = Any()

    fun isSupported(ctx: Context): Boolean = NativeLlm.ensure(ctx.applicationInfo.nativeLibraryDir)
    fun isLoaded(): Boolean = synchronized(lock) { handle != 0L }

    private fun asset(ctx: Context, name: String) = ctx.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }

    /** Blocking; call off the main thread. Throws IllegalStateException with a short reason on failure. */
    fun load(ctx: Context, model: File) = synchronized(lock) {
        if (handle != 0L) return
        check(isSupported(ctx)) { "unsupported_cpu" }
        // v16: never keep Whisper and the LLM both resident when RAM is tight.
        runCatching { kz.utebayev.offlineassistant.core.voice.WhisperEngine.releaseIfTight(ctx) }
        val p = prompt ?: asset(ctx, "llm/prompt.txt").also { prompt = it }
        if (grammar == null) grammar = asset(ctx, "llm/grammar.gbnf")
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        handle = NativeLlm.nativeLoad(model.absolutePath, p, threads, 512)
    }

    /** Blocking; call off the main thread. */
    fun run(query: String): Run {
        running.incrementAndGet()
        try {
            return synchronized(lock) {
                check(handle != 0L) { "not_loaded" }
                val t0 = System.nanoTime()
                val out = NativeLlm.nativeRun(handle, query.take(400), grammar!!, 96)
                Run(out, (System.nanoTime() - t0) / 1_000_000)
            }
        } finally { running.decrementAndGet() }
    }

    private val running = java.util.concurrent.atomic.AtomicInteger(0)
    /** True while a (possibly abandoned) native run is still going; a new run would only queue behind it. */
    fun isBusy(): Boolean = running.get() > 0

    fun release() = synchronized(lock) { if (handle != 0L) { runCatching { NativeLlm.nativeFree(handle) }; handle = 0L } }
}
