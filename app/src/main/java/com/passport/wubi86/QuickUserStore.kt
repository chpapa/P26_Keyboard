package com.passport.wubi86

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.passport.quickcore.UserEntryRow
import com.passport.quickcore.UserModelSink
import com.passport.quickcore.UserPairRow
import java.io.File

/**
 * Keeps what the 速成 profile learned in a SQLite file in no-backup storage, so it is not copied
 * to cloud backup or to another device.
 *
 * The model calls the [UserModelSink] methods on the main thread; they only queue changes.
 * [load] and [write] touch the file and belong on the background thread.
 */
class QuickUserStore(context: Context) : UserModelSink {
    private sealed interface Change {
        class Entry(val row: UserEntryRow) : Change
        class EntryGone(val scope: Int, val code: String, val text: String) : Change
        class Pair(val row: UserPairRow) : Change
        class PairGone(val prev: String, val text: String) : Change
        object Clear : Change
    }

    private val file = databaseFile(context)
    private var queue = ArrayList<Change>()
    private var database: SQLiteDatabase? = null

    /** Called when the first change is queued after a [drain]. */
    var onPending: () -> Unit = {}

    override fun entryChanged(row: UserEntryRow) = add(Change.Entry(row))
    override fun entryRemoved(scope: Int, code: String, text: String) = add(Change.EntryGone(scope, code, text))
    override fun pairChanged(row: UserPairRow) = add(Change.Pair(row))
    override fun pairRemoved(prev: String, text: String) = add(Change.PairGone(prev, text))

    override fun cleared() {
        queue.clear()
        add(Change.Clear)
    }

    private fun add(change: Change) {
        queue.add(change)
        if (queue.size == 1) onPending()
    }

    /** Forgets queued changes without writing them: the stored data was deleted elsewhere. */
    fun dropPending() = queue.clear()

    /** Takes the queued changes; pass the result to [write] on the background thread. */
    fun drain(): Any = queue.also { queue = ArrayList() }

    fun write(drained: Any) {
        @Suppress("UNCHECKED_CAST")
        val changes = drained as List<Change>
        if (changes.isEmpty()) return
        val db = open()
        db.beginTransaction()
        try {
            for (change in changes) {
                when (change) {
                    is Change.Entry -> db.insertWithOnConflict(ENTRY, null, ContentValues().apply {
                        put("scope", change.row.scope)
                        put("code", change.row.code)
                        put("text", change.row.text)
                        put("weight", change.row.weight)
                        put("last_day", change.row.lastDay)
                        put("flags", change.row.flags)
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                    is Change.EntryGone -> db.delete(
                        ENTRY, "scope = ? AND code = ? AND text = ?",
                        arrayOf(change.scope.toString(), change.code, change.text),
                    )
                    is Change.Pair -> db.insertWithOnConflict(PAIR, null, ContentValues().apply {
                        put("prev", change.row.prev)
                        put("text", change.row.text)
                        put("weight", change.row.weight)
                        put("last_day", change.row.lastDay)
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                    is Change.PairGone -> db.delete(PAIR, "prev = ? AND text = ?", arrayOf(change.prev, change.text))
                    Change.Clear -> {
                        db.delete(ENTRY, null, null)
                        db.delete(PAIR, null, null)
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun load(): Pair<List<UserEntryRow>, List<UserPairRow>> {
        val db = open()
        val entries = ArrayList<UserEntryRow>()
        db.rawQuery("SELECT scope, code, text, weight, last_day, flags FROM $ENTRY", null).use { cursor ->
            while (cursor.moveToNext()) {
                entries += UserEntryRow(
                    cursor.getInt(0), cursor.getString(1), cursor.getString(2),
                    cursor.getDouble(3), cursor.getInt(4), cursor.getInt(5),
                )
            }
        }
        val pairs = ArrayList<UserPairRow>()
        db.rawQuery("SELECT prev, text, weight, last_day FROM $PAIR", null).use { cursor ->
            while (cursor.moveToNext()) {
                pairs += UserPairRow(cursor.getString(0), cursor.getString(1), cursor.getDouble(2), cursor.getInt(3))
            }
        }
        return entries to pairs
    }

    fun close() {
        database?.close()
        database = null
    }

    private fun open(): SQLiteDatabase = database ?: openDatabase(file).also { database = it }

    companion object {
        private const val ENTRY = "entry"
        private const val PAIR = "pair"
        private const val VERSION = 1

        private fun databaseFile(context: Context) = File(context.noBackupFilesDir, "quick-user.db")

        private fun openDatabase(file: File): SQLiteDatabase =
            SQLiteDatabase.openOrCreateDatabase(file, null).also { db ->
                if (db.version != VERSION) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS $ENTRY (scope INTEGER NOT NULL, code TEXT NOT NULL, " +
                            "text TEXT NOT NULL, weight REAL NOT NULL, last_day INTEGER NOT NULL, " +
                            "flags INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (scope, code, text))",
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS $PAIR (prev TEXT NOT NULL, text TEXT NOT NULL, " +
                            "weight REAL NOT NULL, last_day INTEGER NOT NULL, PRIMARY KEY (prev, text))",
                    )
                    db.version = VERSION
                }
            }

        /** Deletes everything learned. Works whether or not the keyboard service is running. */
        fun deleteAll(context: Context) {
            val file = databaseFile(context)
            if (!file.exists()) return
            openDatabase(file).use { db ->
                db.delete(ENTRY, null, null)
                db.delete(PAIR, null, null)
            }
        }
    }
}
