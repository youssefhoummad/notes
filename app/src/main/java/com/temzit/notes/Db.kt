package com.temzit.notes

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Db private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "notes3.db", null, 6) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notes(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT NOT NULL DEFAULT ''," +
                "blocks TEXT NOT NULL DEFAULT '[]'," +
                "category INTEGER NOT NULL DEFAULT 0," +
                "created INTEGER NOT NULL," +
                "updated INTEGER NOT NULL," +
                "type INTEGER NOT NULL DEFAULT 0," +
                "theme INTEGER NOT NULL DEFAULT 0," +
                "deleted INTEGER NOT NULL DEFAULT 0," +
                "pinned INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE notes ADD COLUMN type INTEGER NOT NULL DEFAULT 0")
            // migrate: pure-checklist notes become tasks, everything else stays a note
            val cur = db.rawQuery("SELECT id, blocks FROM notes", null)
            while (cur.moveToNext()) {
                val id = cur.getLong(0)
                val blocks = Note.parseBlocks(cur.getString(1) ?: "[]")
                val t = Note.suggestType(blocks)
                if (t != Note.TYPE_NOTE) {
                    val v = ContentValues().apply { put("type", t) }
                    db.update("notes", v, "id = ?", arrayOf(id.toString()))
                }
            }
            cur.close()
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE notes ADD COLUMN theme INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) {
            // imported notes stored one text block per paragraph; merge runs of
            // plain-text paragraphs into single blocks so multi-line selection
            // works in them like in typed notes. Only rewrites notes that change.
            val cur = db.rawQuery("SELECT id, blocks FROM notes", null)
            while (cur.moveToNext()) {
                val id = cur.getLong(0)
                val blocks = Note.parseBlocks(cur.getString(1) ?: "[]")
                val merged = Note.mergePlainTextBlocks(blocks)
                if (merged.size != blocks.size) {
                    val n = Note(); n.blocks = merged
                    val v = ContentValues().apply { put("blocks", n.blocksJson()) }
                    db.update("notes", v, "id = ?", arrayOf(id.toString()))
                }
            }
            cur.close()
        }
        if (oldVersion < 5) {
            // recycle bin: 0 = active, otherwise when it entered the bin
            db.execSQL("ALTER TABLE notes ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 6) {
            // pinned notes stay at the top of the notes list
            db.execSQL("ALTER TABLE notes ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun listNotes(categoryId: Long?, type: Int? = null): List<Note> {
        val out = mutableListOf<Note>()
        // the bin is invisible to every normal list, search, count and export
        val clauses = mutableListOf<String>("deleted = 0")
        val argList = mutableListOf<String>()
        if (categoryId != null) { clauses.add("category = ?"); argList.add(categoryId.toString()) }
        if (type != null) { clauses.add("type = ?"); argList.add(type.toString()) }
        val where = if (clauses.isEmpty()) null else clauses.joinToString(" AND ")
        val args = if (argList.isEmpty()) null else argList.toTypedArray()
        readableDatabase.query("notes", null, where, args, null, null, "updated DESC").use { c ->
            while (c.moveToNext()) out.add(readNote(c))
        }
        return out
    }

    fun noteById(id: Long): Note? {
        readableDatabase.query("notes", null, "id = ?", arrayOf(id.toString()), null, null, null).use { c ->
            return if (c.moveToFirst()) readNote(c) else null
        }
    }

    private fun readNote(c: android.database.Cursor): Note {
        return Note(
            id = c.getLong(0),
            title = c.getString(1) ?: "",
            blocks = Note.parseBlocks(c.getString(2) ?: "[]"),
            categoryId = c.getLong(3),
            created = c.getLong(4),
            updated = c.getLong(5),
            type = if (c.columnCount > 6) c.getInt(6) else Note.TYPE_NOTE,
            theme = if (c.columnCount > 7) c.getInt(7) else 0,
            deletedAt = if (c.columnCount > 8) c.getLong(8) else 0,
            pinned = if (c.columnCount > 9) c.getInt(9) != 0 else false
        )
    }

    fun insertNote(n: Note): Long {
        val v = ContentValues().apply {
            put("title", n.title); put("blocks", n.blocksJson())
            put("category", n.categoryId); put("created", n.created); put("updated", n.updated)
            put("type", n.type); put("theme", n.theme); put("deleted", n.deletedAt)
            put("pinned", if (n.pinned) 1 else 0)
        }
        n.id = writableDatabase.insert("notes", null, v)
        return n.id
    }

    /** Saves a note's content and its own attributes. The bin state is NOT
     *  written here: trashNote/restoreNote own it, so a save that was already
     *  in flight when the note was deleted can no longer bring it back. */
    fun updateNote(n: Note) {
        val v = ContentValues().apply {
            put("title", n.title); put("blocks", n.blocksJson())
            put("category", n.categoryId); put("updated", n.updated)
            put("type", n.type); put("theme", n.theme)
            put("pinned", if (n.pinned) 1 else 0)
        }
        writableDatabase.update("notes", v, "id = ?", arrayOf(n.id.toString()))
    }

    /** Recycle bin: move to bin, restore, and permanent removal. Items stay
     *  BIN_DAYS days, then purgeExpired deletes them for good. */
    fun trashNote(id: Long) {
        val v = ContentValues().apply { put("deleted", System.currentTimeMillis()) }
        writableDatabase.update("notes", v, "id = ?", arrayOf(id.toString()))
    }

    fun restoreNote(id: Long) {
        val v = ContentValues().apply { put("deleted", 0L) }
        writableDatabase.update("notes", v, "id = ?", arrayOf(id.toString()))
    }

    fun listDeleted(): List<Note> {
        val out = mutableListOf<Note>()
        readableDatabase.query("notes", null, "deleted > 0", null, null, null, "deleted DESC").use { c ->
            while (c.moveToNext()) out.add(readNote(c))
        }
        return out
    }

    /** Permanent delete: only the bin (item, empty, purge) calls this. */
    fun deleteNote(id: Long) {
        writableDatabase.delete("notes", "id = ?", arrayOf(id.toString()))
    }

    fun emptyTrash() {
        writableDatabase.delete("notes", "deleted > 0", null)
    }

    /** Deletes bin items older than BIN_DAYS; returns how many were purged. */
    fun purgeExpired(now: Long = System.currentTimeMillis()): Int {
        val cutoff = now - BIN_DAYS * DAY_MS
        return writableDatabase.delete("notes", "deleted > 0 AND deleted < ?", arrayOf(cutoff.toString()))
    }

    fun countDeleted(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM notes WHERE deleted > 0", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun categories(): List<Pair<Long, String>> {
        val out = mutableListOf<Pair<Long, String>>()
        readableDatabase.query("categories", null, null, null, null, null, "name COLLATE NOCASE").use { c ->
            while (c.moveToNext()) out.add(c.getLong(0) to (c.getString(1) ?: ""))
        }
        return out
    }

    fun addCategory(name: String): Long {
        val v = ContentValues().apply { put("name", name.trim()) }
        return try { writableDatabase.insertOrThrow("categories", null, v) } catch (e: Exception) { -1L }
    }

    fun renameCategory(id: Long, name: String) {
        val v = ContentValues().apply { put("name", name.trim()) }
        writableDatabase.update("categories", v, "id = ?", arrayOf(id.toString()))
    }

    fun deleteCategory(id: Long) {
        writableDatabase.delete("categories", "id = ?", arrayOf(id.toString()))
        val v = ContentValues().apply { put("category", 0L) }
        writableDatabase.update("notes", v, "category = ?", arrayOf(id.toString()))
    }

    fun categoryCounts(): Map<Long, Int> {
        val out = mutableMapOf<Long, Int>()
        readableDatabase.rawQuery("SELECT category, COUNT(*) FROM notes WHERE deleted = 0 GROUP BY category", null).use { c ->
            while (c.moveToNext()) out[c.getLong(0)] = c.getInt(1)
        }
        return out
    }

    fun taskNotes(): List<Note> = listNotes(null, Note.TYPE_TASK)

    companion object {
        const val BIN_DAYS = 30L
        const val DAY_MS = 24L * 60 * 60 * 1000
        @Volatile private var inst: Db? = null
        fun get(c: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(c.applicationContext).also { inst = it }
        }
    }

    /** v48: one-time remap of stored theme indices onto the new palette, so
     *  existing notes keep their color family. Single CASE statement: chained
     *  UPDATEs would remap rows twice. */
    fun migrateThemesV2(ctx: Context) {
        val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (p.getBoolean("themes_v2", false)) return
        writableDatabase.execSQL(
            "UPDATE notes SET theme = CASE theme " +
            "WHEN 1 THEN 1 WHEN 2 THEN 4 WHEN 3 THEN 2 WHEN 4 THEN 3 " +
            "WHEN 5 THEN 6 WHEN 6 THEN 8 WHEN 7 THEN 5 ELSE theme END")
        p.edit().putBoolean("themes_v2", true).apply()
    }
}
