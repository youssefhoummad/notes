package com.temzit.notes

import android.content.Intent
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Receiving shared text: ACTION_SEND and PROCESS_TEXT create a note. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareReceiveTest {

    @Before
    fun setUp() {
        val f = Db::class.java.getDeclaredField("inst")
        f.isAccessible = true
        f.set(null, null)
        RuntimeEnvironment.getApplication().deleteDatabase("notes3.db")
    }

    private fun settle() {
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun allNotes(): List<Note> = Db.get(RuntimeEnvironment.getApplication()).listNotes(null)

    @Test
    fun actionSendCreatesANoteWithSubjectAsTitle() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "  نص مشارك من متصفح  ")
            putExtra(Intent.EXTRA_SUBJECT, "عنوان الصفحة")
        }
        Robolectric.buildActivity(MainActivity::class.java, i).setup()
        settle()
        val notes = allNotes()
        assertEquals(1, notes.size)
        assertEquals("عنوان الصفحة", notes[0].title)
        assertEquals("نص مشارك من متصفح", (notes[0].blocks[0] as Block.Text).text)
    }

    @Test
    fun processTextCreatesANoteWithoutTitle() {
        val i = Intent("android.intent.action.PROCESS_TEXT").apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, "نص محدد")
        }
        Robolectric.buildActivity(MainActivity::class.java, i).setup()
        settle()
        val notes = allNotes()
        assertEquals(1, notes.size)
        assertEquals("", notes[0].title)
        assertEquals("نص محدد", (notes[0].blocks[0] as Block.Text).text)
    }

    @Test
    fun launcherStartAndEmptyShareCreateNothing() {
        Robolectric.buildActivity(MainActivity::class.java,
            Intent(Intent.ACTION_MAIN)).setup()
        settle()
        assertTrue(allNotes().isEmpty())
        // a SEND without text is ignored, not saved as an empty note
        val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain" }
        Robolectric.buildActivity(MainActivity::class.java, i).setup()
        settle()
        assertTrue(allNotes().isEmpty())
    }
}
