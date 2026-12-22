#include <jni.h>
#include <string>
#include "dos_llm.h"

static std::string str(JNIEnv * env, jstring s) {
    if (!s) return "";
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string r(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

static jstring jstr(JNIEnv * env, const std::string & s) {
    // Build the Java String from UTF-8 bytes, so a cut multi-byte sequence can't crash NewStringUTF.
    jbyteArray arr = env->NewByteArray((jsize) s.size());
    env->SetByteArrayRegion(arr, 0, (jsize) s.size(), (const jbyte *) s.data());
    jclass cls = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(cls, "<init>", "([BLjava/lang/String;)V");
    jstring cs = env->NewStringUTF("UTF-8");
    return (jstring) env->NewObject(cls, ctor, arr, cs);
}

extern "C" {

JNIEXPORT void JNICALL Java_kz_utebayev_offlineassistant_core_llm_NativeLlm_nativeInit(JNIEnv * env, jclass, jstring dir) {
    std::string d = str(env, dir);
    dos_llm_backend_init(d.c_str());
}

JNIEXPORT jlong JNICALL Java_kz_utebayev_offlineassistant_core_llm_NativeLlm_nativeLoad(JNIEnv * env, jclass, jstring path, jstring prompt, jint threads, jint nCtx) {
    std::string err;
    DosLlm * l = dos_llm_load(str(env, path), str(env, prompt), threads, nCtx, err);
    if (!l) { env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), err.c_str()); return 0; }
    return (jlong) l;
}

JNIEXPORT jstring JNICALL Java_kz_utebayev_offlineassistant_core_llm_NativeLlm_nativeRun(JNIEnv * env, jclass, jlong h, jstring query, jstring grammar, jint maxTokens) {
    if (!h) return jstr(env, "");
    std::string err; double ms = 0;
    std::string out = dos_llm_run((DosLlm *) h, str(env, query), str(env, grammar), maxTokens, ms, err);
    if (!err.empty() && out.empty()) { env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), err.c_str()); return nullptr; }
    return jstr(env, out);
}

JNIEXPORT void JNICALL Java_kz_utebayev_offlineassistant_core_llm_NativeLlm_nativeFree(JNIEnv *, jclass, jlong h) {
    dos_llm_free((DosLlm *) h);
}

}
