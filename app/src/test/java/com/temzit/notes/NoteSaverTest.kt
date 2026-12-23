package com.temzit.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** NoteSaver writes on a background thread from a detached snapshot. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoteSaverTest {

    @Before
    fun setUp() {
        val f = Db::class.java.getDeclaredField("inst")
        f.isAccessible = true
        f.set(null, null)
        RuntimeEnvironment.getApplication().deleteDatabase("notes3.db")
    }

    private fun awaitRows(db: Db, want: Int): List<Note> {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val rows = db.listNotes(null)
            if (rows.size == want) return rows
            Thread.sleep(20)
        }
        return db.listNotes(null)
    }

    @Test
    fun saveInsertsNewNoteAndHandsBackTheId() {
        val db = Db.get(RuntimeEnvironment.getApplication())
        val n = Note(title = "ملاحظة")
        n.blocks.add(Block.Text("نص"))
        NoteSaver.save(RuntimeEnvironment.getApplication(), n)
        val rows = awaitRows(db, 1)
        assertEquals(1, rows.size)
        assertEquals("ملاحظة", rows[0].title)
        assertTrue(n.id != 0L) // the live note got its row id
        assertEquals(n.id, rows[0].id)
    }

    @Test
    fun snapshotIsImmuneToMutationRightAfterSave() {
        val ctx = RuntimeEnvironment.getApplication()
        val db = Db.get(ctx)
        val n = Note(title = "قبل")
        n.blocks.add(Block.Text("نص أول"))
        NoteSaver.save(ctx, n)
        // typing continues on the live note while the write is in flight;
        // the saved row must carry the state at save time, not this mutation
        n.title = "بعد"
        n.blocks.clear()
        val rows = awaitRows(db, 1)
        assertEquals(1, rows.size)
        assertEquals("قبل", rows[0].title)
        assertEquals("نص أول", (rows[0].blocks[0] as Block.Text).text)
    }

    @Test
    fun emptyUnsavedNoteIsDroppedAndEmptySavedNoteIsDeleted() {
        val ctx = RuntimeEnvironment.getApplication()
        val db = Db.get(ctx)
        // empty + id 0: never inserted
        val fresh = Note()
        NoteSaver.save(ctx, fresh)
        Thread.sleep(300)
        assertEquals(0, db.listNotes(null).size)
        // empty + existing id: the row is deleted
        val n = Note(title = "مؤقت")
        db.insertNote(n)
        n.title = ""
        n.blocks.clear()
        NoteSaver.save(ctx, n)
        assertEquals(0, awaitRows(db, 0).size)
    }

    /** Deleting a note from the editor moves it to the bin and finishes the
     *  screen; the pause-save that follows must not bring it back. */
    @Test
    fun trashedNoteStaysInTheBinAfterTheEditorSavesItAgain() {
        val ctx = RuntimeEnvironment.getApplication()
        val db = Db.get(ctx)
        val n = Note(title = "قبل الحذف")
        n.blocks.add(Block.Text("نص"))
        db.insertNote(n)
        // the editor holds this object; deleting moves the row to the bin
        db.trashNote(n.id)
        // ...and leaving the screen saves the note as it was held in memory
        NoteSaver.save(ctx, n)
        Thread.sleep(400)
        assertEquals(0, db.listNotes(null).size)
        val bin = db.listDeleted()
        assertEquals(1, bin.size)
        assertEquals(n.id, bin[0].id)
    }

    /** Two saves in a row: the newer content must be the one on disk, whatever
     *  order the two writer threads used to finish in. */
    @Test
    fun theNewestSaveWinsWhenTwoArriveTogether() {
        val ctx = RuntimeEnvironment.getApplication()
        val db = Db.get(ctx)
        val n = Note(title = "v1")
        n.blocks.add(Block.Text("first"))
        db.insertNote(n)
        n.title = "v2"
        n.blocks.clear()
        n.blocks.add(Block.Text("second"))
        NoteSaver.save(ctx, n)
        n.title = "v3"
        n.blocks.clear()
        n.blocks.add(Block.Text("third"))
        NoteSaver.save(ctx, n)
        Thread.sleep(500)
        val row = db.noteById(n.id)!!
        assertEquals("v3", row.title)
        assertEquals("third", (row.blocks[0] as Block.Text).text)
    }

    /** A new note saved twice before the first write lands is one row, not two. */
    @Test
    fun twoSavesOfANewNoteInsertOneRow() {
        val ctx = RuntimeEnvironment.getApplication()
        val db = Db.get(ctx)
        val n = Note(title = "جديدة")
        n.blocks.add(Block.Text("نص"))
        NoteSaver.save(ctx, n)
        NoteSaver.save(ctx, n)
        Thread.sleep(500)
        val rows = db.listNotes(null)
        assertEquals(1, rows.size)
        assertEquals("جديدة", rows[0].title)
    }
}
