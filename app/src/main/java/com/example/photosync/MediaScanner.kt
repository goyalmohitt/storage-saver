package com.example.photosync

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class ScanProgress(val done: Int, val total: Int, val hashed: Int, val failed: Int)

/**
 * Reads the phone's photo and video library and stores a SHA-256 fingerprint of each file.
 *
 * Scans are incremental: a file whose size and modified time are unchanged since it was last
 * hashed is skipped, so an interrupted scan picks up where it stopped.
 */
class MediaScanner(private val context: Context, private val db: IndexDb) {

    private data class Item(
        val uri: Uri,
        val isVideo: Boolean,
        val name: String,
        val relativePath: String,
        val sizeBytes: Long,
        val dateModifiedSec: Long,
        val dateTakenMs: Long,
        val mimeType: String,
    )

    suspend fun scan(onProgress: (ScanProgress) -> Unit): ScanProgress =
        withContext(Dispatchers.IO) {
            val items = ArrayList<Item>()
            query(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), false, items)
            query(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true, items)

            val known = db.loadKnown()
            val buffer = ByteArray(1 shl 20)
            val unreadable = ArrayList<String>()
            var done = 0
            var hashed = 0
            onProgress(ScanProgress(0, items.size, 0, 0))

            for (item in items) {
                ensureActive()
                val key = item.uri.toString()
                val previous = known[key]
                val unchanged = previous != null &&
                    previous.sizeBytes == item.sizeBytes &&
                    previous.dateModifiedSec == item.dateModifiedSec
                if (!unchanged) {
                    val hash = try {
                        sha256(item.uri, buffer)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Deleted mid-scan, not readable, or a cloud-only placeholder.
                        null
                    }
                    if (hash != null) {
                        db.upsert(
                            MediaEntry(
                                uri = key,
                                isVideo = item.isVideo,
                                name = item.name,
                                relativePath = item.relativePath,
                                sizeBytes = item.sizeBytes,
                                dateModifiedSec = item.dateModifiedSec,
                                dateTakenMs = item.dateTakenMs,
                                mimeType = item.mimeType,
                                sha256 = hash,
                            )
                        )
                        hashed++
                    } else {
                        unreadable += key
                    }
                }
                done++
                onProgress(ScanProgress(done, items.size, hashed, unreadable.size))
            }

            // Drop entries for files that are gone, and stale hashes of files that changed but
            // could not be re-read.
            val seen = items.mapTo(HashSet()) { it.uri.toString() }
            db.delete((known.keys - seen) + unreadable)

            ScanProgress(done, items.size, hashed, unreadable.size)
        }

    private fun query(collection: Uri, isVideo: Boolean, out: MutableList<Item>) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        context.contentResolver.query(collection, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val pathCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val takenCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            while (cursor.moveToNext()) {
                out += Item(
                    uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol)),
                    isVideo = isVideo,
                    name = cursor.getString(nameCol) ?: "",
                    relativePath = cursor.getString(pathCol) ?: "",
                    sizeBytes = cursor.getLong(sizeCol),
                    dateModifiedSec = cursor.getLong(modifiedCol),
                    dateTakenMs = cursor.getLong(takenCol),
                    mimeType = cursor.getString(mimeCol) ?: "",
                )
            }
        }
    }

    private suspend fun sha256(uri: Uri, buffer: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        // Ask for the original bytes. Otherwise Android strips location data and the hash is of
        // a modified file. Needs ACCESS_MEDIA_LOCATION.
        val stream = context.contentResolver.openInputStream(MediaStore.setRequireOriginal(uri))
            ?: throw IOException("Cannot open $uri")
        stream.use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }
}

private val HEX_DIGITS = "0123456789abcdef".toCharArray()

/** Lowercase hex, written by hand so the result never depends on the phone's locale. */
private fun ByteArray.toHex(): String {
    val out = CharArray(size * 2)
    for (i in indices) {
        val value = this[i].toInt() and 0xff
        out[i * 2] = HEX_DIGITS[value ushr 4]
        out[i * 2 + 1] = HEX_DIGITS[value and 0x0f]
    }
    return String(out)
}
