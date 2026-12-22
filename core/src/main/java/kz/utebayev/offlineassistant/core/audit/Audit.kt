package kz.utebayev.offlineassistant.core.audit

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kz.utebayev.offlineassistant.core.security.Hashing

@Entity(tableName = "audit_log")
data class AuditEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val category: String,
    val event: String,
    val detail: String,
    val prevHash: String,
    val hash: String,
)

/** Hash chain: each entry commits to the previous one, so edits or deletions are detectable. */
object AuditChain {
    val GENESIS: String = "0".repeat(64)
    fun hash(prev: String, ts: Long, category: String, event: String, detail: String): String =
        Hashing.sha256Hex(listOf(prev, ts.toString(), category, event, detail).joinToString("\u001f"))

    /** Returns the id of the first broken entry, or null if the chain is intact. */
    fun firstBroken(entries: List<AuditEntry>): Long? {
        var prev = GENESIS
        for (e in entries) {
            if (e.prevHash != prev || e.hash != hash(e.prevHash, e.timestamp, e.category, e.event, e.detail)) return e.id
            prev = e.hash
        }
        return null
    }
}

/** Append-only: there is no update or delete method, and SQL triggers forbid both. */
@Dao
interface AuditDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: AuditEntry): Long

    @Query("SELECT * FROM audit_log ORDER BY id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AuditEntry>>

    @Query("SELECT * FROM audit_log ORDER BY id DESC LIMIT 1")
    suspend fun last(): AuditEntry?

    @Query("SELECT * FROM audit_log ORDER BY id ASC")
    suspend fun allAscending(): List<AuditEntry>
}

@Database(entities = [AuditEntry::class], version = 1, exportSchema = false)
abstract class AuditDatabase : RoomDatabase() {
    abstract fun dao(): AuditDao
}

class AuditLogger private constructor(private val db: AuditDatabase) {
    private val mutex = Mutex()
    val dao: AuditDao get() = db.dao()

    suspend fun log(category: String, event: String, detail: String = "") {
        mutex.withLock {
            val prev = dao.last()?.hash ?: AuditChain.GENESIS
            val ts = System.currentTimeMillis()
            val d = detail.take(4000)
            dao.insert(AuditEntry(timestamp = ts, category = category, event = event, detail = d, prevHash = prev,
                hash = AuditChain.hash(prev, ts, category, event, d)))
        }
    }

    suspend fun verify(): Long? = AuditChain.firstBroken(dao.allAscending())

    companion object {
        @Volatile private var instance: AuditLogger? = null

        fun get(ctx: Context): AuditLogger = instance ?: synchronized(this) {
            instance ?: AuditLogger(
                Room.databaseBuilder(ctx.applicationContext, AuditDatabase::class.java, "audit.db")
                    .addCallback(object : RoomDatabase.Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL("CREATE TRIGGER IF NOT EXISTS audit_no_update BEFORE UPDATE ON audit_log BEGIN SELECT RAISE(ABORT, 'audit log is append-only'); END")
                            db.execSQL("CREATE TRIGGER IF NOT EXISTS audit_no_delete BEFORE DELETE ON audit_log BEGIN SELECT RAISE(ABORT, 'audit log is append-only'); END")
                        }
                    })
                    .build()
            ).also { instance = it }
        }
    }
}
