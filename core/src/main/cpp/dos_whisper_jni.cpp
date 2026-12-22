// Offline speech recognition on whisper.cpp (pinned commit, see tools/fetch_whisper.sh), linked against the SAME ggml
// as libdosllm (llama.cpp build), so there is one ggml in the process. The output is plain TEXT; Kotlin treats it as
// recognized speech DATA that still goes through the owner's normal rule path. Nothing here can act on the phone.
#include <jni.h>
#include <string>
#include <mutex>
#include "whisper.h"
#include "ggml-backend.h"

// whisper.cpp calls ggml_backend_cpu_buffer_type() directly, but with GGML_BACKEND_DL that symbol lives in the
// dlopen'ed CPU backend module (libggml-cpu-<variant>.so). Asking the CPU device for its buffer type would call back
// into this function (infinite recursion), so the real symbol is looked up with dlsym in the loaded CPU module.
#include <dlfcn.h>
#include <link.h>
#include <cstring>

typedef ggml_backend_buffer_type_t (*cpu_buft_fn)(void);
static cpu_buft_fn g_cpu_buft = nullptr;

static int find_cpu_module(struct dl_phdr_info * info, size_t, void *) {
    const char * name = info->dlpi_name;
    if (!name || !strstr(name, "libggml-cpu")) return 0;
    void * h = dlopen(name, RTLD_NOW | RTLD_NOLOAD);
    if (!h) return 0;
    g_cpu_buft = (cpu_buft_fn) dlsym(h, "ggml_backend_cpu_buffer_type");
    return g_cpu_buft ? 1 : 0;
}

extern "C" ggml_backend_buffer_type_t ggml_backend_cpu_buffer_type(void) {
    if (!g_cpu_buft) dl_iterate_phdr(find_cpu_module, nullptr);
    return g_cpu_buft ? g_cpu_buft() : nullptr;
}

static std::string str(JNIEnv * env, jstring s) {
    if (!s) return "";
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string r(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

static jstring jstr(JNIEnv * env, const std::string & s) {
    jbyteArray arr = env->NewByteArray((jsize) s.size());
    env->SetByteArrayRegion(arr, 0, (jsize) s.size(), (const jbyte *) s.data());
    jclass cls = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(cls, "<init>", "([BLjava/lang/String;)V");
    jstring cs = env->NewStringUTF("UTF-8");
    return (jstring) env->NewObject(cls, ctor, arr, cs);
}

static void quiet_log(enum ggml_log_level, const char *, void *) {}

struct DosWhisper { whisper_context * ctx = nullptr; std::mutex mu; };

extern "C" {

JNIEXPORT jlong JNICALL Java_kz_utebayev_offlineassistant_core_voice_NativeWhisper_nativeLoad(JNIEnv * env, jclass, jstring path) {
    whisper_log_set(quiet_log, nullptr);
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    cp.flash_attn = false;
    whisper_context * ctx = whisper_init_from_file_with_params(str(env, path).c_str(), cp);
    if (!ctx) { env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "whisper_load_failed"); return 0; }
    auto * w = new DosWhisper(); w->ctx = ctx;
    return (jlong) w;
}

JNIEXPORT jstring JNICALL Java_kz_utebayev_offlineassistant_core_voice_NativeWhisper_nativeTranscribe(JNIEnv * env, jclass, jlong h,
        jfloatArray pcm, jstring lang, jstring prompt, jint threads) {
    auto * w = (DosWhisper *) h;
    if (!w || !w->ctx || !pcm) return jstr(env, "");
    std::string l = str(env, lang), p = str(env, prompt);
    jsize n = env->GetArrayLength(pcm);
    float * data = env->GetFloatArrayElements(pcm, nullptr);
    std::lock_guard<std::mutex> g(w->mu);
    whisper_full_params fp = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    fp.n_threads = threads > 0 ? threads : 4;
    fp.translate = false;
    fp.no_context = true;
    fp.no_timestamps = true;
    fp.single_segment = true;
    fp.print_special = false; fp.print_progress = false; fp.print_realtime = false; fp.print_timestamps = false;
    fp.suppress_blank = true;
    fp.suppress_nst = true;
    fp.temperature = 0.0f;
    fp.temperature_inc = 0.0f; // one pass: no slow fallback re-decoding on a short command
    fp.max_tokens = 64;
    fp.language = l.empty() ? "kk" : l.c_str();
    fp.detect_language = false;
    fp.initial_prompt = p.empty() ? nullptr : p.c_str();
    int rc = whisper_full(w->ctx, fp, data, (int) n);
    env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);
    if (rc != 0) { env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "whisper_full_failed"); return nullptr; }
    std::string out;
    int ns = whisper_full_n_segments(w->ctx);
    for (int i = 0; i < ns; i++) { const char * t = whisper_full_get_segment_text(w->ctx, i); if (t) out += t; }
    return jstr(env, out);
}

JNIEXPORT void JNICALL Java_kz_utebayev_offlineassistant_core_voice_NativeWhisper_nativeFree(JNIEnv *, jclass, jlong h) {
    auto * w = (DosWhisper *) h;
    if (!w) return;
    { std::lock_guard<std::mutex> g(w->mu); if (w->ctx) whisper_free(w->ctx); w->ctx = nullptr; }
    delete w;
}

}
