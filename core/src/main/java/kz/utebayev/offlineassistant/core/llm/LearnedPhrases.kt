package kz.utebayev.offlineassistant.core.llm

import kz.utebayev.offlineassistant.core.policy.CommandNorm
import kz.utebayev.offlineassistant.core.voice.VoiceText

/**
 * Phrases the owner approved («Бұл сөзді осы командаға жаттап алайын ба?» -> Иә). Key = normalized phrase,
 * value = canonical intent JSON, which is validated again on every use exactly like model output.
 * Storage is injected so this stays a pure, unit-tested class.
 */
class LearnedPhrases(private val load: () -> Map<String, String>, private val save: (Map<String, String>) -> Unit) {
    private var map: MutableMap<String, String>? = null
    private fun m(): MutableMap<String, String> = map ?: LinkedHashMap(load()).also { map = it }

    fun lookup(phrase: String): String? = key(phrase)?.let { m()[it] }
    fun all(): List<Pair<String, String>> = m().entries.map { it.key to it.value }

    fun learn(phrase: String, json: String): Boolean {
        val k = key(phrase) ?: return false
        val mm = m()
        if (mm.size >= MAX && k !in mm) mm.remove(mm.keys.first())
        mm[k] = json; save(mm); return true
    }

    fun forget(key: String) { val mm = m(); if (mm.remove(key) != null) save(mm) }

    companion object {
        const val MAX = 200
        fun key(phrase: String): String? =
            CommandNorm.normalize(VoiceText.normalize(phrase)).trim().replace(Regex("\\s+"), " ").takeIf { it.length in 2..200 }
    }
}
