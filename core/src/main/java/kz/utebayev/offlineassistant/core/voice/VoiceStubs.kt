package kz.utebayev.offlineassistant.core.voice

/**
 * Offline speech recognition. Recognized text is routed as Input.Owner(text, Origin.OWNER_VOICE), i.e. exactly
 * like typed text. Voice alone never unlocks sensitive actions: ActionGate still requires BiometricPrompt.
 */
interface OfflineSpeechInput {
    val isAvailable: Boolean
    /** One utterance: partial results while speaking, then one final text (may be empty). */
    fun listenOnce(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit)
    fun stop()
}

object UnavailableSpeechInput : OfflineSpeechInput {
    override val isAvailable = false
    override fun listenOnce(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) = onError("no model")
    override fun stop() {}
}

interface SpeechOutput {
    val isAvailable: Boolean
    fun speak(text: String)
    fun stop() {}
}

object SilentSpeechOutput : SpeechOutput {
    override val isAvailable = false
    override fun speak(text: String) {}
}
