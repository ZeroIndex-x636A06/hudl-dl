package dev.caleb.hudlgrab.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A timed mark on a video. A null [endMs] is a single point; otherwise it is a play range. */
data class Mark(
    val id: Long,
    val videoKey: String,
    val startMs: Long,
    val endMs: Long?,
    val label: String,
    val createdAt: Long,
) {
    val isPlay: Boolean get() = endMs != null
}

/** Synchronous store for marks and resume positions. Callers do I/O off the main thread. */
class MarkStore(private val db: FilmDb, private val now: () -> Long = System::currentTimeMillis) {

    private val _version = MutableStateFlow(0L)

    /** Bumped on every write so the UI knows to re-read. */
    val version: StateFlow<Long> = _version.asStateFlow()

    fun marks(videoKey: String): List<Mark> =
        db.readableDatabase.query(
            "mark", null, "video_key = ?", arrayOf(videoKey), null, null, "start_ms ASC, id ASC"
        ).use { it.toMarks() }

    fun addMark(
        videoKey: String,
        displayName: String,
        size: Long,
        startMs: Long,
        endMs: Long?,
        label: String,
    ): Mark {
        val createdAt = now()
        val id = write {
            ensureVideo(videoKey, displayName, size)
            insert("mark", null, Mark(0, videoKey, startMs, endMs, label, createdAt).toValues())
        }
        check(id != -1L) { "mark insert failed" }
        return Mark(id, videoKey, startMs, endMs, label, createdAt)
    }

    fun rename(id: Long, label: String) {
        write {
            update("mark", ContentValues().apply { put("label", label) }, "id = ?", arrayOf(id.toString()))
        }
    }

    /** Deletes the mark and returns it, or null if it did not exist. */
    fun delete(id: Long): Mark? = write {
        val mark = query("mark", null, "id = ?", arrayOf(id.toString()), null, null, null)
            .use { if (it.moveToFirst()) it.toMark() else null }
        if (mark != null) delete("mark", "id = ?", arrayOf(id.toString()))
        mark
    }

    /** Re-inserts a mark with its original id (undo of [delete]). */
    fun restore(mark: Mark) {
        write {
            insert("mark", null, ContentValues(mark.toValues()).apply { put("id", mark.id) })
        }
    }

    fun markCounts(): Map<String, Int> =
        db.readableDatabase.rawQuery("SELECT video_key, COUNT(*) FROM mark GROUP BY video_key", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) }
        }

    fun position(videoKey: String): Long? =
        db.readableDatabase.query("video", arrayOf("last_position_ms"), "key = ?", arrayOf(videoKey), null, null, null)
            .use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }

    fun savePosition(videoKey: String, displayName: String, size: Long, positionMs: Long) {
        write {
            ensureVideo(videoKey, displayName, size)
            update(
                "video",
                ContentValues().apply {
                    put("last_position_ms", positionMs)
                    put("updated_at", now())
                },
                "key = ?",
                arrayOf(videoKey),
            )
        }
    }

    /** Removes the video row; its marks go with it through the foreign-key cascade. */
    fun deleteVideo(videoKey: String) {
        write { delete("video", "key = ?", arrayOf(videoKey)) }
    }

    fun recordSeen(visibleKeys: Set<String>) {
        if (visibleKeys.isEmpty()) return
        val seen = now()
        // Bookkeeping only: nothing the UI shows changes, so version is not bumped.
        write(bump = false) {
            for (key in visibleKeys) {
                update("video", ContentValues().apply { put("last_seen_at", seen) }, "key = ?", arrayOf(key))
            }
        }
    }

    /**
     * Deletes videos not in [visibleKeys] that have not been seen within [GRACE_MS].
     * Does nothing unless [fullVisibility] is true, because a partial listing cannot
     * tell a missing file from one that is simply not shown. Returns the rows deleted.
     */
    fun prune(visibleKeys: Set<String>, fullVisibility: Boolean): Int {
        if (!fullVisibility) return 0
        val cutoff = now() - GRACE_MS
        // Bumps version only when rows were actually deleted; see the controller ruling.
        val deleted = write(bump = false) {
            val stale = rawQuery("SELECT key FROM video WHERE last_seen_at < ?", arrayOf(cutoff.toString()))
                .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            var count = 0
            for (key in stale) {
                if (key !in visibleKeys) {
                    delete("video", "key = ?", arrayOf(key))
                    count++
                }
            }
            count
        }
        if (deleted > 0) _version.value += 1
        return deleted
    }

    /** Videos that have marks but are not in [visibleKeys]. */
    fun orphanCount(visibleKeys: Set<String>): Int =
        db.readableDatabase.rawQuery("SELECT DISTINCT video_key FROM mark", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            .count { it !in visibleKeys }

    /** Runs [block] in one transaction, then bumps [version] unless [bump] is false. */
    private fun <T> write(bump: Boolean = true, block: SQLiteDatabase.() -> T): T {
        val database = db.writableDatabase
        database.beginTransaction()
        val result = try {
            database.block().also { database.setTransactionSuccessful() }
        } finally {
            database.endTransaction()
        }
        if (bump) _version.value += 1
        return result
    }

    /** Inserts the video row, or refreshes its name and size if it exists. New rows are marked seen now. */
    private fun SQLiteDatabase.ensureVideo(key: String, displayName: String, size: Long) {
        val inserted = insertWithOnConflict(
            "video",
            null,
            ContentValues().apply {
                put("key", key)
                put("display_name", displayName)
                put("size", size)
                put("last_seen_at", now())
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
        if (inserted == -1L) {
            update(
                "video",
                ContentValues().apply {
                    put("display_name", displayName)
                    put("size", size)
                },
                "key = ?",
                arrayOf(key),
            )
        }
    }

    private fun Mark.toValues(): ContentValues = ContentValues().apply {
        put("video_key", videoKey)
        put("start_ms", startMs)
        if (endMs == null) putNull("end_ms") else put("end_ms", endMs)
        put("label", label)
        put("created_at", createdAt)
    }

    private fun Cursor.toMarks(): List<Mark> = buildList { while (moveToNext()) add(toMark()) }

    private fun Cursor.toMark(): Mark {
        val endIndex = getColumnIndexOrThrow("end_ms")
        return Mark(
            id = getLong(getColumnIndexOrThrow("id")),
            videoKey = getString(getColumnIndexOrThrow("video_key")),
            startMs = getLong(getColumnIndexOrThrow("start_ms")),
            endMs = if (isNull(endIndex)) null else getLong(endIndex),
            label = getString(getColumnIndexOrThrow("label")) ?: "",
            createdAt = getLong(getColumnIndexOrThrow("created_at")),
        )
    }

    companion object {
        const val GRACE_MS = 30L * 24 * 60 * 60 * 1000
    }
}
