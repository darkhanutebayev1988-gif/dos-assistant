package kz.utebayev.offlineassistant.core.llm

import kz.utebayev.offlineassistant.core.policy.LocalIntent

/**
 * STAGE 3 (not implemented): on-device LLM via llama.cpp (JNI) or MediaPipe LLM Inference.
 * Its output is a PROPOSAL (Origin.LOCAL_MODEL_PROPOSAL): it must be shown to the owner and confirmed
 * before CommandRouter.ownerConfirmed() is called. It never gets INTERNET (core has none).
 */
interface LocalLlm {
    val isAvailable: Boolean
    suspend fun generate(prompt: String, maxTokens: Int = 256): String
    suspend fun proposeIntent(ownerText: String): LocalIntent? = null
}

object NoLocalLlm : LocalLlm {
    override val isAvailable = false
    override suspend fun generate(prompt: String, maxTokens: Int): String = ""
}
