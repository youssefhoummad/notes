package com.temzit.notes

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Runs the real SQLite migrations under Robolectric: builds an old-version
 * database by hand, opens it through Db at the current version, and checks the
 * rewritten rows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DbMigrationTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        context.deleteDatabase("notes3.db")
    }

    @After
    fun tearDown() {
        context.deleteDatabase("notes3.db")
    }

    private fun newDb(): Db {
        val c = Db::class.java.getDeclaredConstructor(Context::class.java)
        c.isAccessible = true
        return c.newInstance(context)
    }

    private fun insertNote(db: SQLiteDatabase, title: String, blocksJson: String, withV2Columns: Boolean) {
        val v = ContentValues().apply {
            put("title", title)
            put("blocks", blocksJson)
            put("category", 0)
            put("created", 1000L)
            put("updated", 1000L)
            if (withV2Columns) put("type", 0)
        }
        db.insert("notes", null, v)
    }

    @Test
    fun themeRemapV2() {
        // notes stored with the OLD palette indices keep their color family
        val db = newDb()
        for (i in 1..7) {
            val v = ContentValues().apply {
                put("title", "n$i"); put("blocks", "[]"); put("category", 0)
                put("created", 1000L); put("updated", 1000L); put("type", 0); put("theme", i)
            }
            db.writableDatabase.insert("notes", null, v)
        }
        db.migrateThemesV2(context)
        val got = mutableMapOf<String, Int>()
        db.writableDatabase.rawQuery("SELECT title, theme FROM notes", null).use { c ->
            while (c.moveToNext()) got[c.getString(0)] = c.getInt(1)
        }
        val expect = mapOf("n1" to 1, "n2" to 4, "n3" to 2, "n4" to 3,
            "n5" to 6, "n6" to 8, "n7" to 5)
        assertEquals(expect, got)
        // idempotent: a second run changes nothing
        db.migrateThemesV2(context)
        val again = mutableMapOf<String, Int>()
        db.writableDatabase.rawQuery("SELECT title, theme FROM notes", null).use { c ->
            while (c.moveToNext()) again[c.getString(0)] = c.getInt(1)
        }
        assertEquals(expect, again)
    }

    private fun blocksJsonOf(vararg blocks: Block): String {
        val n = Note()
        blocks.forEach { n.blocks.add(it) }
        return n.blocksJson()
    }

    @Test
    fun migrationV1toCurrentMergesBlocksAndSetsTypes() {
        // a v1 database: no type/theme columns yet
        val path = context.getDatabasePath("notes3.db").absolutePath
        val raw = SQLiteDatabase.openOrCreateDatabase(path, null)
        raw.execSQL(
            "CREATE TABLE notes(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT NOT NULL DEFAULT ''," +
                "blocks TEXT NOT NULL DEFAULT '[]'," +
                "category INTEGER NOT NULL DEFAULT 0," +
                "created INTEGER NOT NULL," +
                "updated INTEGER NOT NULL)"
        )
        raw.execSQL("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
        raw.version = 1
        // note with unmerged plain paragraphs + a checklist
        insertNote(raw, "mixed", blocksJsonOf(
            Block.Text("أول"), Block.Text("ثاني"),
            Block.Checklist(mutableListOf(CheckItem("مهمة", false)))
        ), withV2Columns = false)
        // note with only a checklist: becomes a task
        insertNote(raw, "task", blocksJsonOf(
            Block.Checklist(mutableListOf(CheckItem("أ", false), CheckItem("ب", true)))
        ), withV2Columns = false)
        raw.close()

        // opening through Db (version 4) runs onUpgrade 1 -> 4
        val db = newDb().writableDatabase
        val cur = db.rawQuery("SELECT title, blocks, type, theme FROM notes ORDER BY id", null)
        assertTrue(cur.moveToFirst())

        // mixed note: paragraphs merged into one text block, stays a note
        assertEquals("mixed", cur.getString(0))
        val merged = Note.parseBlocks(cur.getString(1))
        assertEquals(2, merged.size)
        assertEquals("أول\n\nثاني", (merged[0] as Block.Text).text)
        assertTrue(merged[1] is Block.Checklist)
        assertEquals(Note.TYPE_NOTE, cur.getInt(2))
        assertEquals(0, cur.getInt(3))

        // checklist-only note: became a task, items untouched
        assertTrue(cur.moveToNext())
        assertEquals("task", cur.getString(0))
        val taskBlocks = Note.parseBlocks(cur.getString(1))
        assertEquals(1, taskBlocks.size)
        assertEquals(2, (taskBlocks[0] as Block.Checklist).items.size)
        assertEquals(Note.TYPE_TASK, cur.getInt(2))
        cur.close()
    }

    @Test
    fun migrationV3toCurrentOnlyMerges() {
        // a v3 database: type/theme exist, blocks still unmerged
        val path = context.getDatabasePath("notes3.db").absolutePath
        val raw = SQLiteDatabase.openOrCreateDatabase(path, null)
        raw.execSQL(
            "CREATE TABLE notes(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT NOT NULL DEFAULT ''," +
                "blocks TEXT NOT NULL DEFAULT '[]'," +
                "category INTEGER NOT NULL DEFAULT 0," +
                "created INTEGER NOT NULL," +
                "updated INTEGER NOT NULL," +
                "type INTEGER NOT NULL DEFAULT 0," +
                "theme INTEGER NOT NULL DEFAULT 0)"
        )
        raw.execSQL("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
        raw.version = 3
        insertNote(raw, "merge me", blocksJsonOf(Block.Text("x"), Block.Text("y"), Block.Text("z")), withV2Columns = true)
        // styled block breaks the run: only adjacent plain paragraphs merge
        insertNote(raw, "partial", blocksJsonOf(Block.Text("x"), Block.Text("y", bold = true), Block.Text("z")), withV2Columns = true)
        raw.close()

        val db = newDb().writableDatabase
        val cur = db.rawQuery("SELECT title, blocks, type FROM notes ORDER BY id", null)
        assertTrue(cur.moveToFirst())
        val m1 = Note.parseBlocks(cur.getString(1))
        assertEquals(1, m1.size)
        assertEquals("x\n\ny\n\nz", (m1[0] as Block.Text).text)
        assertTrue(cur.moveToNext())
        val m2 = Note.parseBlocks(cur.getString(1))
        assertEquals(3, m2.size)
        // a pure-checklist note that was already typed stays typed (no re-suggest)
        assertEquals(0, cur.getInt(2))
        cur.close()
    }
}
