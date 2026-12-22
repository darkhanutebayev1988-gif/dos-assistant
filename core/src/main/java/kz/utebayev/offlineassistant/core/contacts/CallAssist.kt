package kz.utebayev.offlineassistant.core.contacts

/** Pure rules for the WhatsApp call-button helper (unit-tested). No Android types here. */
object CallButtons {
    private val VOICE_IDS = listOf("menuitem_call", "voice_call", "menuitem_voice_call", "call_btn", "audio_call")
    private val VIDEO_IDS = listOf("menuitem_video_call", "video_call", "menuitem_video", "video_call_btn")
    private val VOICE_DESC = listOf("аудиоқоңырау", "аудио қоңырау", "қоңырау", "аудиозвонок", "аудио звонок", "звонок", "голосовой звонок", "voice call", "audio call", "call")
    private val VIDEO_DESC = listOf("видеоқоңырау", "видео қоңырау", "видеозвонок", "видео звонок", "видеовызов", "video call")
    private val CONFIRM = setOf("қоңырау шалу", "позвонить", "call", "ok", "ок", "иә", "да", "yes", "шалу")

    /** Full ids to look up, for both WhatsApp and WhatsApp Business. */
    fun idCandidates(video: Boolean): List<String> =
        (if (video) VIDEO_IDS else VOICE_IDS).flatMap { listOf("com.whatsapp:id/" + it, "com.whatsapp.w4b:id/" + it) }

    fun idMatches(viewId: String?, video: Boolean): Boolean {
        if (viewId == null) return false
        val short = viewId.substringAfter(":id/", "")
        return short in (if (video) VIDEO_IDS else VOICE_IDS)
    }

    private fun norm(s: String) = s.lowercase().replace('ё', 'е').replace(Regex("\\s+"), " ").trim()

    /** Voice never matches a video description, and the other way round. */
    fun descMatches(desc: String?, video: Boolean): Boolean {
        if (desc.isNullOrBlank()) return false
        val d = norm(desc)
        val isVideo = d.contains("видео") || d.contains("video")
        if (video != isVideo) return false
        val list = if (video) VIDEO_DESC else VOICE_DESC
        return list.any { d == it || d.startsWith("$it ") }
    }

    /** Loose check that the chat header belongs to the contact we meant to call (name or the phone number). */
    fun titleMatches(title: String?, targetName: String, targetDigits: String?): Boolean {
        if (title.isNullOrBlank()) return false
        val td = title.filter { it.isDigit() }
        if (td.length >= 7 && targetDigits != null && targetDigits.length >= 7 && td.takeLast(10) == targetDigits.takeLast(10)) return true
        return ContactMatcher.score(targetName, title) >= 0.6
    }

    fun confirmLabel(text: String?): Boolean = text != null && norm(text) in CONFIRM
}

/**
 * One-shot permission slip. Dos arms it only right after a biometric-confirmed WhatsApp call; it expires after [ttlMs]
 * and is consumed by the first click (plus a short window for WhatsApp's own "Call X?" dialog).
 */
class CallAssistToken(private val ttlMs: Long = 8000, private val confirmMs: Long = 4000) {
    enum class Phase { IDLE, ARMED, CLICKED }
    var name = ""; private set
    var digits: String? = null; private set
    var video = false; private set
    private var phase = Phase.IDLE
    private var expiresAt = 0L
    private var confirmUntil = 0L

    @Synchronized fun arm(name: String, digits: String?, video: Boolean, now: Long) {
        this.name = name; this.digits = digits; this.video = video
        phase = Phase.ARMED; expiresAt = now + ttlMs; confirmUntil = 0L
    }

    @Synchronized fun phase(now: Long): Phase {
        if (phase == Phase.ARMED && now > expiresAt) phase = Phase.IDLE
        if (phase == Phase.CLICKED && now > confirmUntil) phase = Phase.IDLE
        return phase
    }

    /** The call button was pressed once: the token is spent, only the confirm dialog window remains. */
    @Synchronized fun markClicked(now: Long) {
        if (phase(now) != Phase.ARMED) return
        phase = Phase.CLICKED; confirmUntil = now + confirmMs
    }

    @Synchronized fun disarm() { phase = Phase.IDLE }
}

/** Process-wide holder shared by the ViewModel (arms) and DosCallAssistService (acts). */
object CallAssist {
    val token = CallAssistToken()
    @Volatile var onClicked: (() -> Unit)? = null
}
