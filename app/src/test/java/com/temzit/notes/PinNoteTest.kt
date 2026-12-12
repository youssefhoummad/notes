package com.temzit.notes

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Pinning a note to the top of the list (his request): stored, migrated,
 *  sorted first and toggled from the note's own menu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PinNoteTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun pinnedSurvivesSaveAndLoad() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val db = Db.get(TestKit.app)
        val a = Note(); a.title = "مثبتة"; a.blocks.add(Block.Text("نص"))
        val id = db.insertNote(a)
        a.pinned = true
        db.updateNote(a)
        assertTrue(db.noteById(id)!!.pinned)
        val b = Note(); b.title = "عادية"; b.blocks.add(Block.Text("نص"))
        val idB = db.insertNote(b)
        assertFalse(db.noteById(idB)!!.pinned)
        // the flag travels with the whole list too
        val all = db.listNotes(null)
        assertEquals(listOf("مثبتة"), all.filter { it.pinned }.map { it.title })
    }

    @Test
    fun pinnedNotesComeFirstAndKeepTheirOwnOrder() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val db = Db.get(TestKit.app)
        fun add(title: String, updated: Long): Note {
            val n = Note(); n.title = title; n.blocks.add(Block.Text("نص")); n.updated = updated
            db.insertNote(n); return n
        }
        val old = add("قديمة", 1000)
        add("وسطى", 2000)
        add("جديدة", 3000)
        val again = add("أحدث", 4000)
        old.pinned = true
        db.updateNote(old)
        again.pinned = true
        db.updateNote(again)
        val ordered = NoteOrder.pinnedFirst(db.listNotes(null))
        // pinned first (each group in updated-DESC order), then the rest
        assertEquals(listOf("أحدث", "قديمة", "جديدة", "وسطى"), ordered.map { it.title })
    }

    @Test
    fun oldDatabaseGainsThePinnedColumn() {
        context.deleteDatabase("notes3.db")
        val path = context.getDatabasePath("notes3.db")
        path.parentFile?.mkdirs()
        val raw = SQLiteDatabase.openOrCreateDatabase(path, null)
        raw.execSQL(
            "CREATE TABLE notes(id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT NOT NULL DEFAULT '',blocks TEXT NOT NULL DEFAULT '[]'," +
                "category INTEGER NOT NULL DEFAULT 0,created INTEGER NOT NULL," +
                "updated INTEGER NOT NULL,type INTEGER NOT NULL DEFAULT 0," +
                "theme INTEGER NOT NULL DEFAULT 0,deleted INTEGER NOT NULL DEFAULT 0)")
        raw.execSQL("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
        raw.execSQL("INSERT INTO notes(title,blocks,created,updated) VALUES('قديمة','[]',1,1)")
        raw.version = 5
        raw.close()
        val db = newDb()
        val notes = db.listNotes(null)
        assertEquals(1, notes.size)
        assertFalse(notes[0].pinned)
        // and a fresh pin writes into the upgraded column
        notes[0].pinned = true
        db.updateNote(notes[0])
        assertTrue(db.noteById(notes[0].id)!!.pinned)
        db.close()
    }

    @Test
    fun theNoteMenuPinsAndUnpins() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val db = Db.get(TestKit.app)
        val n = Note(); n.title = "ملاحظة"; n.blocks.add(Block.Text("نص"))
        db.insertNote(n)
        val a = Robolectric.buildActivity(SurfaceEditorActivity::class.java,
            Intent(TestKit.app, SurfaceEditorActivity::class.java).putExtra("note_id", n.id))
            .create().start().resume().visible().get()
        TestKit.settle(400)
        a.togglePin()
        TestKit.settle(600) // the save runs on its own thread
        assertTrue(Db.get(TestKit.app).noteById(n.id)!!.pinned)
        a.togglePin()
        TestKit.settle(600)
        assertFalse(Db.get(TestKit.app).noteById(n.id)!!.pinned)
    }

    @Test
    fun theSelectionBarPinsAndUnpinsTheSelection() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val db = Db.get(TestKit.app)
        for (t in listOf("أ", "ب", "ج")) {
            val n = Note(); n.title = t; n.blocks.add(Block.Text("نص")); db.insertNote(n)
        }
        // nothing pinned: the action pins the whole selection
        assertTrue(NotePins.targetState(db.listNotes(null)))
        assertTrue(NotePins.apply(db, db.listNotes(null)))
        assertTrue(db.listNotes(null).all { it.pinned })
        // everything pinned: the same control unpins it
        assertFalse(NotePins.targetState(db.listNotes(null)))
        assertFalse(NotePins.apply(db, db.listNotes(null)))
        assertTrue(db.listNotes(null).none { it.pinned })
        // mixed: one pinned, one not -> pin everything
        val notes = db.listNotes(null)
        notes[0].pinned = true
        db.updateNote(notes[0])
        assertTrue(NotePins.targetState(db.listNotes(null)))
    }

    @Test
    fun theSelectionBarCarriesThePinActionAwayFromDelete() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        TestKit.seed()
        val m = Robolectric.buildActivity(MainActivity::class.java)
            .create().start().resume().visible().get()
        TestKit.settle(800)
        val pin = m.findViewById<android.view.View>(R.id.btnSelPin)
        val share = m.findViewById<android.view.View>(R.id.btnSelShare)
        val del = m.findViewById<android.view.View>(R.id.btnSelDelete)
        val bar = pin.parent as android.view.ViewGroup
        assertTrue("pin sits before share", bar.indexOfChild(pin) < bar.indexOfChild(share))
        assertTrue("pin sits away from delete", bar.indexOfChild(pin) < bar.indexOfChild(del))
    }

    private fun newDb(): Db {
        val c = Db::class.java.getDeclaredConstructor(Context::class.java)
        c.isAccessible = true
        val db = c.newInstance(context)
        // opening is what runs onUpgrade
        db.readableDatabase
        return db
    }
}
