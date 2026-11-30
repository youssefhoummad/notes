package com.temzit.notes

import android.content.ContentValues
import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The recycle bin at the database level: trash, restore, purge, empty. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BinTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: Db

    @Before
    fun setUp() {
        context.deleteDatabase("notes3.db")
        val c = Db::class.java.getDeclaredConstructor(Context::class.java)
        c.isAccessible = true
        db = c.newInstance(context)
    }

    @After
    fun tearDown() {
        context.deleteDatabase("notes3.db")
    }

    private fun add(title: String, type: Int = Note.TYPE_NOTE, category: Long = 0): Long {
        val n = Note()
        n.title = title; n.type = type; n.categoryId = category
        n.blocks.add(Block.Text("محتوى $title"))
        db.insertNote(n)
        return n.id
    }

    @Test
    fun trashHidesFromListsAndCountsAndRestoreBringsItBack() {
        val cat = db.addCategory("عمل")
        val a = add("أ", category = cat)
        val b = add("ب", type = Note.TYPE_TASK)
        db.trashNote(a)
        // gone from the normal lists and the category chip counts
        assertEquals(listOf("ب"), db.listNotes(null).map { it.title })
        assertEquals(listOf("ب"), db.taskNotes().map { it.title })
        assertEquals(null, db.categoryCounts()[cat])
        // visible in the bin with its data intact
        val bin = db.listDeleted()
        assertEquals(1, bin.size)
        assertEquals("أ", bin[0].title)
        assertTrue(bin[0].deletedAt > 0)
        assertEquals(cat, bin[0].categoryId)
        // restore puts it back exactly where it was
        db.restoreNote(a)
        assertEquals(setOf("أ", "ب"), db.listNotes(null).map { it.title }.toSet())
        assertEquals(1, db.categoryCounts()[cat])
        assertEquals(0L, db.noteById(a)!!.deletedAt)
        assertTrue(db.listDeleted().isEmpty())
        db.trashNote(b) // tasks bin the same way
        assertEquals(listOf("ب"), db.listDeleted().map { it.title })
    }

    @Test
    fun purgeRemovesOnlyExpiredItems() {
        val fresh = add("حديث")
        val old = add("قديم")
        val active = add("نشط")
        db.trashNote(fresh)
        db.trashNote(old)
        // age the old one past the 30 days
        val past = System.currentTimeMillis() - (Db.BIN_DAYS + 1) * Db.DAY_MS
        val v = ContentValues().apply { put("deleted", past) }
        db.writableDatabase.update("notes", v, "id = ?", arrayOf(old.toString()))
        assertEquals(1, db.purgeExpired())
        assertEquals(listOf("حديث"), db.listDeleted().map { it.title })
        assertTrue(db.listNotes(null).any { it.id == active })
    }

    @Test
    fun emptyTrashClearsOnlyTheBin() {
        val a = add("أ")
        val b = add("ب")
        db.trashNote(a)
        db.emptyTrash()
        assertTrue(db.listDeleted().isEmpty())
        assertEquals(listOf("ب"), db.listNotes(null).map { it.title })
    }

    @Test
    fun daysLeftCountsDownFromThirty() {
        val now = System.currentTimeMillis()
        assertEquals(30L, BinAdapter.daysLeft(now, now))
        assertEquals(29L, BinAdapter.daysLeft(now - Db.DAY_MS, now))
        assertEquals(1L, BinAdapter.daysLeft(now - 29 * Db.DAY_MS, now))
        // still in the bin means at least one day is shown, never zero
        assertEquals(1L, BinAdapter.daysLeft(now - 40 * Db.DAY_MS, now))
    }

    @Test
    fun upgradeFromV4KeepsExistingNotesActive() {
        // hand-build a v4 database, then open it through Db at v5
        context.deleteDatabase("notes3.db")
        val v4 = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(
            context.getDatabasePath("notes3.db"), null)
        v4.execSQL(
            "CREATE TABLE notes(id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT NOT NULL DEFAULT '', blocks TEXT NOT NULL DEFAULT '[]'," +
                "category INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL," +
                "updated INTEGER NOT NULL, type INTEGER NOT NULL DEFAULT 0," +
                "theme INTEGER NOT NULL DEFAULT 0)")
        v4.execSQL("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
        v4.execSQL("INSERT INTO notes(title, blocks, category, created, updated, type, theme) " +
            "VALUES('موجودة', '[]', 0, 1, 1, 0, 0)")
        v4.version = 4
        v4.close()
        val upgraded = db // opening through Db runs onUpgrade to v5
        val notes = upgraded.listNotes(null)
        assertEquals(listOf("موجودة"), notes.map { it.title })
        assertEquals(0L, notes[0].deletedAt)
    }
}
