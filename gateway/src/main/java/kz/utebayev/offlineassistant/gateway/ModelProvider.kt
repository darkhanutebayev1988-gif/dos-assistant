package kz.utebayev.offlineassistant.gateway

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import kz.utebayev.offlineassistant.ipc.IpcContract
import java.io.FileNotFoundException

/**
 * Read-only: serves ONLY verified model files (Vosk zips, the pinned LLM, the pinned Whisper model) to the core app (signature permission + caller check).
 * No query/insert/update/delete.
 */
class ModelProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read-only")
        if (callingPackage != IpcContract.CORE_PACKAGE) throw SecurityException("caller not allowed")
        val id = uri.lastPathSegment ?: throw FileNotFoundException()
        if (!IpcContract.isKnownModel(id)) throw FileNotFoundException()
        val d = ModelDownloader(context!!)
        if (!d.isVerified(id)) throw FileNotFoundException("model not downloaded or not verified")
        return ParcelFileDescriptor.open(d.fileFor(id), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "application/octet-stream"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = throw UnsupportedOperationException()
}
