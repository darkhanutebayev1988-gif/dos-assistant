package kz.utebayev.offlineassistant.core.policy

import kz.utebayev.offlineassistant.core.util.rxI

/** Complaints or questions about the previous result: «қалай табылмады», «бар ғой», «почему не нашёл», «why didn't you find». */
object FollowUp {
    private val COMPLAINT = rxI(
        "(?:(?<!\\p{L})(?:қалай|калай|неге|неліктен|почему|зачем|why)\\s+(?:\\p{L}+\\s+){0,3}?(?:табылмады|таппады\\p{L}*|таппадың|шықпады|болмады|істемедің|" +
            "не\\s+нашёл|не\\s+нашел|не\\s+нашла|не\\s+работает|не\\s+получилось|не\\s+понял|didn't|did\\s+not|not\\s+found|didn't\\s+find|failed)|" +
            "(?<!\\p{L})бар\\s+ғой(?!\\p{L})|(?<!\\p{L})бар\\s+гой(?!\\p{L})|он\\s+же\\s+есть|ведь\\s+есть|" +
            "(?<!\\p{L})(?:табылмады|таппадың|не\\s+нашёл|не\\s+нашел)\\s*(?:ғой|гой|же)?\\s*[?!]*$)"
    )
    private val RETRY = rxI("^(?:иә|ия|да|yes)?[\\s,]*(?:\\p{L}+\\s+){0,2}?(?:орнатылған|орнатылган|установлен\\p{L}*|installed|қайта\\s+көр\\p{L}*|тағы\\s+байқа\\p{L}*|попробуй\\s+ещ[её]|повтори|try\\s+again)\\s*[.!]*$")
    /** «иә, орнатылған», «қайта көр», «тағы байқа»: retry the last failed action. */
    fun isRetry(text: String): Boolean = RETRY.containsMatchIn(text.trim())

    fun isComplaint(text: String): Boolean = COMPLAINT.containsMatchIn(text.trim())
}
