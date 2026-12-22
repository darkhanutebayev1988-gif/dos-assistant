package kz.utebayev.offlineassistant.core.policy

import kz.utebayev.offlineassistant.core.util.rxI

/** «...аласың ба?», «можешь ли ты...», «can you ...»: a question about abilities, never an action. */
object Capability {
    private val QUESTION = rxI(
        "(?:(?:аласың|аласыз|алатын|алады|алмайсың|аласындар)\\s*(?:ба|бе|па|пе|ма|ме)(?!\\p{L})|" +
            "(?<!\\p{L})(?:можешь|можете|может|умеешь|умеете|способен|способна)\\s+ли(?!\\p{L})|(?<!\\p{L})ты\\s+умеешь(?!\\p{L})|" +
            "(?<!\\p{L})(?:can|could)\\s+you(?!\\p{L})|are\\s+you\\s+able|do\\s+you\\s+know\\s+how)"
    )
    fun isQuestion(text: String): Boolean = QUESTION.containsMatchIn(text)

    private val WA = rxI("ватсап")
    private val WA_CALL = rxI("(?:звон|званд|қоңырау|позвон|(?<!\\p{L})call|вызов|видео|video)")
    private val TOPICS = listOf(
        "money" to rxI("(?:ақша|теңге|деньг|денег|перевод|переведи|аудар|(?<!\\p{L})pay|transfer|money|оплат|төле)"),
        "scam" to rxI("(?:алаяқ|мошенн|scam|fraud|фишинг|phishing)"),
        "alarm" to rxI("(?:оят|будильник|разбуди|(?<!\\p{L})alarm|wake\\s+me|оятқыш)"),
        "reminder" to rxI("(?:еске\\s*сал|напомн|remind)"),
        "sms" to rxI("(?:(?<!\\p{L})смс|(?<!\\p{L})sms|хабарлама\\s+жібер)"),
        "messages" to rxI("(?:хабар|сообщен|message|хат(?!\\p{L})|ватсап)"),
        "calls" to rxI("(?:пропущен|журнал\\s+звонк|call\\s+log|қоңыраулар)"),
        "call" to rxI("(?:звон|званд|қоңырау|позвон|(?<!\\p{L})call|(?<!\\p{L})dial)"),
        "screen" to rxI("(?:экран|screen|төмен\\s+түсір|жоғары\\s+көтер|батырма\\p{L}*\\s+бас|нажми|прокрут|листай|қолданба\\p{L}*\\s+жап|закрой\\s+прилож)"),
        "open" to rxI("(?:(?<!\\p{L})аш(?!\\p{L})|ашу|открыв|открой|(?<!\\p{L})open|қолданба|приложен|(?<!\\p{L})app)"),
        "online" to rxI("(?:сұра|спрос|(?<!\\p{L})ask|сұрақ|вопрос|жауап|ответ|интернет|internet|search|поиск)"),
    )

    /** wa_call, money, scam, alarm, reminder, sms, messages, calls, call, open, online or other. */
    fun topic(text: String): String {
        if (WA.containsMatchIn(text) && WA_CALL.containsMatchIn(text)) return "wa_call"
        return TOPICS.firstOrNull { it.second.containsMatchIn(text) }?.first ?: "other"
    }
}
