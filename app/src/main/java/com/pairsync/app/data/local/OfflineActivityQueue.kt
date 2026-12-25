package com.pairsync.app.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.Instant

/**
 * Durable SQLite queue for outbound activity uploads and offline secret-letter deletion retries.
 *
 * Uses Android's built-in SQLite API so no extra dependency is needed and events survive process
 * deaths, Doze mode, and transient network outages.
 */
class OfflineActivityQueue private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    data class PendingActivity(
        val localId: Long,
        val userId: String,
        val pairCode: String,
        val type: String,
        val title: String,
        val body: String,
        val dedupeKey: String?,
        val attempts: Int,
        val createdAt: Long
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PENDING_ACTIVITY (
                local_id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id TEXT NOT NULL,
                pair_code TEXT NOT NULL,
                type TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                dedupe_key TEXT UNIQUE,
                attempts INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PENDING_LETTER_DELETES (
                letter_id INTEGER PRIMARY KEY,
                pair_code TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_CONSUMED_LETTERS (
                letter_id INTEGER PRIMARY KEY,
                consumed_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    /**
     * Persists an activity entry before any network call.
     *
     * Returns `true` when the row is durably queued (or was already queued with the same
     * [dedupeKey]), meaning callers may safely advance provider cursors.
     */
    @Synchronized
    fun enqueueActivity(
        userId: String,
        pairCode: String,
        type: String,
        title: String,
        body: String,
        dedupeKey: String? = null
    ): Boolean = runCatching {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("user_id", userId)
            put("pair_code", pairCode)
            put("type", type)
            put("title", title.trim().take(MAX_TITLE_LEN))
            put("body", body.trim().take(MAX_BODY_LEN))
            if (dedupeKey != null) put("dedupe_key", dedupeKey) else putNull("dedupe_key")
            put("attempts", 0)
            put("created_at", System.currentTimeMillis())
        }
        val rowId = db.insertWithOnConflict(
            TABLE_PENDING_ACTIVITY,
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        )
        pruneActivitiesIfNeeded(db)
        if (rowId != -1L) {
            true
        } else if (dedupeKey != null) {
            db.query(
                TABLE_PENDING_ACTIVITY,
                arrayOf("local_id"),
                "dedupe_key = ?",
                arrayOf(dedupeKey),
                null,
                null,
                null,
                "1"
            ).use { it.moveToFirst() }
        } else {
            false
        }
    }.getOrDefault(false)

    /** Returns up to [limit] queued activity entries in FIFO order. */
    @Synchronized
    fun peekActivities(limit: Int = 40): List<PendingActivity> = runCatching {
        val db = readableDatabase
        db.query(
            TABLE_PENDING_ACTIVITY,
            arrayOf(
                "local_id", "user_id", "pair_code", "type",
                "title", "body", "dedupe_key", "attempts", "created_at"
            ),
            null,
            null,
            null,
            null,
            "local_id ASC",
            limit.toString()
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        PendingActivity(
                            localId = cursor.getLong(0),
                            userId = cursor.getString(1),
                            pairCode = cursor.getString(2),
                            type = cursor.getString(3),
                            title = cursor.getString(4),
                            body = cursor.getString(5),
                            dedupeKey = if (cursor.isNull(6)) null else cursor.getString(6),
                            attempts = cursor.getInt(7),
                            createdAt = cursor.getLong(8)
                        )
                    )
                }
            }
        }
    }.getOrDefault(emptyList())

    /** Deletes a queued activity after successful upload or non-retryable rejection. */
    @Synchronized
    fun removeActivity(localId: Long) {
        runCatching {
            writableDatabase.delete(
                TABLE_PENDING_ACTIVITY,
                "local_id = ?",
                arrayOf(localId.toString())
            )
        }
    }

    /** Increments failure count; drops entries stuck beyond [MAX_ATTEMPTS]. */
    @Synchronized
    fun recordActivityFailure(localId: Long) {
        runCatching {
            val db = writableDatabase
            db.execSQL(
                "UPDATE $TABLE_PENDING_ACTIVITY SET attempts = attempts + 1 WHERE local_id = ?",
                arrayOf(localId)
            )
            db.delete(
                TABLE_PENDING_ACTIVITY,
                "local_id = ? AND attempts >= ?",
                arrayOf(localId.toString(), MAX_ATTEMPTS.toString())
            )
        }
    }

    /** Number of activities currently waiting to upload. */
    @Synchronized
    fun pendingActivityCount(): Int = runCatching {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM $TABLE_PENDING_ACTIVITY", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
    }.getOrDefault(0)

    /** Clears pending activities when unpairing or resetting the device. */
    @Synchronized
    fun clearPendingActivities() {
        runCatching {
            writableDatabase.delete(TABLE_PENDING_ACTIVITY, null, null)
        }
    }

    /* ----------------------------------------------------------- secret letters */

    /**
     * Records a letter as permanently read on this device and queues remote deletion so an
     * offline dismissal never re-shows the letter and finishes deleting when connectivity returns.
     */
    @Synchronized
    fun markLetterConsumedAndQueueDelete(letterId: Long, pairCode: String) {
        runCatching {
            val db = writableDatabase
            val now = Instant.now().toEpochMilli()
            db.insertWithOnConflict(
                TABLE_CONSUMED_LETTERS,
                null,
                ContentValues().apply {
                    put("letter_id", letterId)
                    put("consumed_at", now)
                },
                SQLiteDatabase.CONFLICT_REPLACE
            )
            db.insertWithOnConflict(
                TABLE_PENDING_LETTER_DELETES,
                null,
                ContentValues().apply {
                    put("letter_id", letterId)
                    put("pair_code", pairCode)
                    put("created_at", now)
                },
                SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    /** Returns all letter IDs that were already dismissed on this device. */
    @Synchronized
    fun getConsumedLetterIds(): Set<Long> = runCatching {
        readableDatabase.query(
            TABLE_CONSUMED_LETTERS,
            arrayOf("letter_id"),
            null,
            null,
            null,
            null,
            null
        ).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) {
                    add(cursor.getLong(0))
                }
            }
        }
    }.getOrDefault(emptySet())

    /** Returns `(letterId, pairCode)` entries awaiting remote deletion. */
    @Synchronized
    fun peekPendingLetterDeletes(): List<Pair<Long, String>> = runCatching {
        readableDatabase.query(
            TABLE_PENDING_LETTER_DELETES,
            arrayOf("letter_id", "pair_code"),
            null,
            null,
            null,
            null,
            "created_at ASC"
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getLong(0) to cursor.getString(1))
                }
            }
        }
    }.getOrDefault(emptyList())

    /** Marks a remote letter deletion as finished. */
    @Synchronized
    fun removePendingLetterDelete(letterId: Long) {
        runCatching {
            writableDatabase.delete(
                TABLE_PENDING_LETTER_DELETES,
                "letter_id = ?",
                arrayOf(letterId.toString())
            )
        }
    }

    private fun pruneActivitiesIfNeeded(db: SQLiteDatabase) {
        val count = db.rawQuery("SELECT COUNT(*) FROM $TABLE_PENDING_ACTIVITY", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        if (count <= MAX_QUEUE_SIZE) return
        val excess = count - MAX_QUEUE_SIZE
        db.execSQL(
            """
            DELETE FROM $TABLE_PENDING_ACTIVITY WHERE local_id IN (
                SELECT local_id FROM $TABLE_PENDING_ACTIVITY ORDER BY local_id ASC LIMIT ?
            )
            """.trimIndent(),
            arrayOf(excess)
        )
    }

    companion object {
        private const val DB_NAME = "pairsync_offline_queue.db"
        private const val DB_VERSION = 1
        private const val TABLE_PENDING_ACTIVITY = "pending_activity"
        private const val TABLE_PENDING_LETTER_DELETES = "pending_letter_deletes"
        private const val TABLE_CONSUMED_LETTERS = "consumed_letters"
        private const val MAX_QUEUE_SIZE = 500
        private const val MAX_ATTEMPTS = 50
        private const val MAX_TITLE_LEN = 240
        private const val MAX_BODY_LEN = 2_000

        @Volatile
        private var instance: OfflineActivityQueue? = null

        fun get(context: Context): OfflineActivityQueue =
            instance ?: synchronized(this) {
                instance ?: OfflineActivityQueue(context).also { instance = it }
            }
    }
}
