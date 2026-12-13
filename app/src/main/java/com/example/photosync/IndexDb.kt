package com.example.photosync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** One photo or video on this phone, with the fingerprint of its file bytes. */
data class MediaEntry(
    val uri: String,
    val isVideo: Boolean,
    val name: String,
    val relativePath: String,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val dateTakenMs: Long,
    val mimeType: String,
    val sha256: String,
)

data class IndexStats(val photos: Int, val videos: Int, val totalBytes: Long)

/** Size and modified time of a file when it was last hashed; if both still match, the hash is reused. */
data class KnownFile(val sizeBytes: Long, val dateModifiedSec: Long)

/**
 * Local index of every photo and video that has been hashed.
 *
 * The index can always be rebuilt by scanning again, so schema changes simply drop it.
 */
class IndexDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "media_index.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE media (
                uri TEXT PRIMARY KEY NOT NULL,
                is_video INTEGER NOT NULL,
                name TEXT NOT NULL,
                relative_path TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                date_modified_sec INTEGER NOT NULL,
                date_taken_ms INTEGER NOT NULL,
                mime_type TEXT NOT NULL,
                sha256 TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX media_sha256 ON media(sha256)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS media")
        onCreate(db)
    }

    /** Every indexed file, keyed by its MediaStore URI. */
    fun loadKnown(): Map<String, KnownFile> {
        val known = HashMap<String, KnownFile>()
        readableDatabase
            .rawQuery("SELECT uri, size_bytes, date_modified_sec FROM media", null)
            .use { cursor ->
                while (cursor.moveToNext()) {
                    known[cursor.getString(0)] = KnownFile(cursor.getLong(1), cursor.getLong(2))
                }
            }
        return known
    }

    fun upsert(entry: MediaEntry) {
        val values = ContentValues().apply {
            put("uri", entry.uri)
            put("is_video", if (entry.isVideo) 1 else 0)
            put("name", entry.name)
            put("relative_path", entry.relativePath)
            put("size_bytes", entry.sizeBytes)
            put("date_modified_sec", entry.dateModifiedSec)
            put("date_taken_ms", entry.dateTakenMs)
            put("mime_type", entry.mimeType)
            put("sha256", entry.sha256)
        }
        writableDatabase.insertWithOnConflict("media", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun delete(uris: Collection<String>) {
        if (uris.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (uri in uris) {
                db.delete("media", "uri = ?", arrayOf(uri))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun stats(): IndexStats {
        var photos = 0
        var videos = 0
        var totalBytes = 0L
        readableDatabase
            .rawQuery(
                "SELECT is_video, COUNT(*), COALESCE(SUM(size_bytes), 0) FROM media GROUP BY is_video",
                null,
            )
            .use { cursor ->
                while (cursor.moveToNext()) {
                    if (cursor.getInt(0) == 1) videos = cursor.getInt(1) else photos = cursor.getInt(1)
                    totalBytes += cursor.getLong(2)
                }
            }
        return IndexStats(photos, videos, totalBytes)
    }
}
