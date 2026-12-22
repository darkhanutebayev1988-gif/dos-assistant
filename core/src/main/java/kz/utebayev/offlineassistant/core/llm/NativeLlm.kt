package kz.utebayev.offlineassistant.core.llm

/** JNI bridge to llama.cpp (libdosllm.so). Only arm64-v8a / x86_64 builds ship it; elsewhere [available] is false. */
object NativeLlm {
    @Volatile private var state = 0 // 0 = not tried, 1 = ok, -1 = unavailable

    fun ensure(nativeLibDir: String): Boolean {
        if (state != 0) return state == 1
        synchronized(this) {
            if (state != 0) return state == 1
            state = try { System.loadLibrary("dosllm"); nativeInit(nativeLibDir); 1 } catch (_: Throwable) { -1 }
        }
        return state == 1
    }

    @JvmStatic external fun nativeInit(backendDir: String)
    @JvmStatic external fun nativeLoad(modelPath: String, prompt: String, threads: Int, nCtx: Int): Long
    @JvmStatic external fun nativeRun(handle: Long, query: String, grammar: String, maxTokens: Int): String
    @JvmStatic external fun nativeFree(handle: Long)
}
