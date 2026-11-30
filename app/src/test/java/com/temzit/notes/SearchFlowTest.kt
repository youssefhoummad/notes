package com.temzit.notes

import android.os.Looper
import android.view.View
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The main-screen search bar, driven on the real MainActivity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchFlowTest {

    private lateinit var act: MainActivity

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        resetDbSingleton()
        ctx.deleteDatabase("notes3.db")
        val db = Db.get(ctx)
        val a = Note(); a.title = "قائمة التسوق"; db.insertNote(a)
        val b = Note(); b.title = "أفكار"; db.insertNote(b)
        act = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settleUntil { itemCount() == 2 }
    }

    /** Robolectric reuses the sandbox across a class's test methods, so the Db
     *  singleton outlives deleteDatabase; drop it first for a clean database. */
    private fun resetDbSingleton() {
        val f = Db::class.java.getDeclaredField("inst")
        f.isAccessible = true
        f.set(null, null)
    }

    private fun settleUntil(cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (cond()) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun itemCount(): Int =
        act.findViewById<RecyclerView>(R.id.recycler).adapter?.itemCount ?: -1

    @Test fun searchIconSwapsTheTitleRowForTheSearchBar() {
        act.findViewById<View>(R.id.btnSearch).performClick()
        assertEquals(View.GONE, act.findViewById<View>(R.id.titleRow).visibility)
        assertEquals(View.VISIBLE, act.findViewById<View>(R.id.searchRow).visibility)
        // system back leaves search mode and restores the title row
        act.onBackPressedDispatcher.onBackPressed()
        assertEquals(View.VISIBLE, act.findViewById<View>(R.id.titleRow).visibility)
        assertEquals(View.GONE, act.findViewById<View>(R.id.searchRow).visibility)
    }

    @Test fun typingFiltersTheNotesList() {
        act.findViewById<View>(R.id.btnSearch).performClick()
        act.findViewById<EditText>(R.id.searchInput).setText("تسوق")
        settleUntil { itemCount() == 1 }
        assertEquals(1, itemCount())
        // empty result state shows the no-results text
        act.findViewById<EditText>(R.id.searchInput).setText("شيء غير موجود إطلاقا")
        settleUntil { itemCount() == 0 }
        assertEquals(View.VISIBLE, act.findViewById<View>(R.id.emptyView).visibility)
        assertEquals(act.getString(R.string.search_no_results),
            act.findViewById<android.widget.TextView>(R.id.emptyView).text)
    }
}
