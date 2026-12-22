package kz.utebayev.offlineassistant.core.voice

import kz.utebayev.offlineassistant.ipc.IpcContract

/** Kotlin view of the pinned catalog shared with the gateway (single source of truth: IpcContract). */
data class SpeechModel(val id: String, val dirName: String, val sha256: String, val bytes: Long)

object ModelCatalog {
    val all: List<SpeechModel> = IpcContract.MODEL_IDS.indices.map {
        SpeechModel(IpcContract.MODEL_IDS[it], IpcContract.MODEL_NAMES[it], IpcContract.MODEL_SHA256[it], IpcContract.MODEL_BYTES[it])
    }
    fun byId(id: String?): SpeechModel? = all.firstOrNull { it.id == id }
    fun bySha(sha: String): SpeechModel? = all.firstOrNull { it.sha256.equals(sha, ignoreCase = true) }
}
