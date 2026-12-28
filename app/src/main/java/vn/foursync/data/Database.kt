package vn.foursync.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import vn.foursync.sync.DeleteCandidate
import vn.foursync.sync.DeleteQueue
import vn.foursync.sync.Digest
import vn.foursync.sync.DigestCache
import vn.foursync.sync.LocalItem
import vn.foursync.sync.SyncError
import vn.foursync.sync.SyncLog

data class LogEntry(val time: Long, val file: String, val code: String, val message: String) {
    val isError get() = code.isNotEmpty()
}

/** What must survive a restart: known checksums, files waiting to be deleted, and the log. */
class Database private constructor(context: Context) : SQLiteOpenHelper(context, "sync.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE digest(uri TEXT PRIMARY KEY, name TEXT, size INTEGER, modified INTEGER, version INTEGER, sha1 TEXT, length INTEGER)")
        db.execSQL("CREATE TABLE pending_delete(uri TEXT PRIMARY KEY, group_id TEXT, name TEXT, size INTEGER, taken INTEGER, modified INTEGER, version INTEGER, sha1 TEXT)")
        db.execSQL("CREATE TABLE log(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, file TEXT, code TEXT, message TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    val digests = object : DigestCache {
        override fun find(item: LocalItem): Digest? = readableDatabase.rawQuery(
            "SELECT sha1, length FROM digest WHERE uri=? AND name=? AND size=? AND modified=? AND version=?",
            arrayOf(item.uri, item.name, "${item.size}", "${item.modifiedAt}", "${item.version}"),
        ).use { if (it.moveToFirst()) Digest(it.getString(0), it.getLong(1)) else null }

        override fun save(item: LocalItem, digest: Digest) {
            writableDatabase.replace("digest", null, ContentValues().apply {
                put("uri", item.uri)
                put("name", item.name)
                put("size", item.size)
                put("modified", item.modifiedAt)
                put("version", item.version)
                put("sha1", digest.sha1)
                put("length", digest.length)
            })
        }
    }

    val deletes = object : DeleteQueue {
        override fun add(candidates: List<DeleteCandidate>) = transaction { db ->
            for ((groupId, item, sha1) in candidates) {
                db.replace("pending_delete", null, ContentValues().apply {
                    put("uri", item.uri)
                    put("group_id", groupId)
                    put("name", item.name)
                    put("size", item.size)
                    put("taken", item.takenAt)
                    put("modified", item.modifiedAt)
                    put("version", item.version)
                    put("sha1", sha1)
                })
            }
        }

        override fun all(): List<DeleteCandidate> = readableDatabase.rawQuery(
            "SELECT group_id, uri, name, size, taken, modified, version, sha1 FROM pending_delete", null,
        ).use { c ->
            c.map {
                val item = LocalItem(getString(1), getString(2), getLong(3), getLong(4), getLong(5), getLong(6))
                DeleteCandidate(getString(0), item, getString(7))
            }
        }

        override fun remove(uris: Collection<String>) = transaction { db ->
            uris.forEach { db.delete("pending_delete", "uri=?", arrayOf(it)) }
        }
    }

    val log = object : SyncLog {
        override fun info(message: String, file: String) = write(file, "", message)

        override fun error(error: SyncError, file: String) =
            write(file, error.code.id, "${error.code.text} ${error.detail}".trim())

        private fun write(file: String, code: String, message: String) {
            writableDatabase.insert("log", null, ContentValues().apply {
                put("time", System.currentTimeMillis())
                put("file", file)
                put("code", code)
                put("message", message)
            })
        }
    }

    /** Newest first. */
    fun logEntries(errorsOnly: Boolean, limit: Int = LOG_SIZE): List<LogEntry> = readableDatabase.rawQuery(
        "SELECT time, file, code, message FROM log ${if (errorsOnly) "WHERE code<>''" else ""} ORDER BY id DESC LIMIT $limit", null,
    ).use { c -> c.map { LogEntry(getLong(0), getString(1), getString(2), getString(3)) } }

    fun trimLog() {
        writableDatabase.execSQL("DELETE FROM log WHERE id <= (SELECT MAX(id) FROM log) - $LOG_SIZE")
    }

    private fun transaction(block: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun <T> Cursor.map(row: Cursor.() -> T): List<T> = buildList { while (moveToNext()) add(row()) }

    companion object {
        private const val LOG_SIZE = 5000

        @Volatile
        private var instance: Database? = null

        fun get(context: Context): Database = instance ?: synchronized(this) {
            instance ?: Database(context.applicationContext).also { instance = it }
        }
    }
}
