package dev.caleb.hudlgrab.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Marks and resume positions. Pass name = null for an in-memory database (tests). */
class FilmDb(context: Context, name: String? = "film.db") :
    SQLiteOpenHelper(context, name, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.execSQL("PRAGMA foreign_keys=ON")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE video (" +
                "key TEXT PRIMARY KEY, " +
                "display_name TEXT, " +
                "size INTEGER, " +
                "last_position_ms INTEGER, " +
                "updated_at INTEGER, " +
                "last_seen_at INTEGER)"
        )
        db.execSQL(
            "CREATE TABLE mark (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "video_key TEXT REFERENCES video(key) ON DELETE CASCADE, " +
                "start_ms INTEGER, " +
                "end_ms INTEGER NULL, " +
                "label TEXT, " +
                "created_at INTEGER)"
        )
        db.execSQL("CREATE INDEX mark_video_key ON mark(video_key)")
    }

    // Version 1 is the first schema; nothing to upgrade yet.
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    companion object {
        const val VERSION = 1
    }
}
