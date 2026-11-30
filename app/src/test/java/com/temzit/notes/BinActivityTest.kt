package com.temzit.notes

import android.os.Looper
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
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

/** The bin screen: shows trashed items with their countdown, restores them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BinActivityTest {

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

    private fun trashOne(title: String) {
        val db = Db.get(RuntimeEnvironment.getApplication())
        val n = Note(); n.title = title
        n.blocks.add(Block.Text("نص"))
        db.insertNote(n)
        db.trashNote(n.id)
    }

    @Test
    fun trashedNoteAppearsWithCountdownAndRestoresFromTheRow() {
        trashOne("فكرة قديمة")
        val act = Robolectric.buildActivity(BinActivity::class.java).setup().get()
        settle()
        val recycler = act.findViewById<RecyclerView>(R.id.recyclerBin)
        assertEquals(1, recycler.adapter!!.itemCount)
        val row = recycler.getChildAt(0)
        assertEquals("فكرة قديمة", row.findViewById<TextView>(R.id.binItemTitle).text.toString())
        val info = row.findViewById<TextView>(R.id.binItemInfo).text.toString()
        assertTrue(info.contains("30"))
        row.findViewById<ImageButton>(R.id.binItemRestore).performClick()
        settle()
        assertEquals(0, recycler.adapter!!.itemCount)
        // restored means visible again in the normal list
        assertEquals(listOf("فكرة قديمة"),
            Db.get(RuntimeEnvironment.getApplication()).listNotes(null).map { it.title })
    }

    @Test
    fun emptyBinShowsTheEmptyHint() {
        val act = Robolectric.buildActivity(BinActivity::class.java).setup().get()
        settle()
        assertEquals(android.view.View.VISIBLE, act.findViewById<TextView>(R.id.binEmpty).visibility)
    }
}
