package com.temzit.notes

import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The main screen layout contract and the recreation state restore on
 *  MainActivity. The app is portrait-only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainLayoutTest {

    private fun inflateMain(): View {
        val ctx = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Notes3)
        return LayoutInflater.from(ctx).inflate(R.layout.activity_main, null)
    }

    @Test
    fun portraitLayoutKeepsEveryIdMainNeeds() {
        val view = inflateMain()
        intArrayOf(
            R.id.titleRow, R.id.screenTitle, R.id.btnSearch, R.id.btnFolders,
            R.id.btnSettings, R.id.searchRow, R.id.btnSearchBack, R.id.searchInput,
            R.id.chipsScroll, R.id.chipsRow, R.id.recycler, R.id.emptyView,
            R.id.selectionBar, R.id.btnSelClose, R.id.selCount, R.id.btnSelMove,
            R.id.btnSelShare, R.id.btnSelDelete, R.id.bottomRow, R.id.fab,
            R.id.tabsBar, R.id.tabTasks, R.id.tabTasksIcon, R.id.tabTasksLabel,
            R.id.tabNotes, R.id.tabNotesIcon, R.id.tabNotesLabel
        ).forEach { assertNotNull("missing view id $it", view.findViewById<View>(it)) }
    }

    @Test
    fun portraitStillUsesTheBottomRowLayout() {
        val row = inflateMain().findViewById<LinearLayout>(R.id.bottomRow)
        assertEquals(LinearLayout.HORIZONTAL, row.orientation)
    }

    @Test
    fun recreationRestoresTabAndSearch() {
        RuntimeEnvironment.getApplication().deleteDatabase("notes3.db")
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val act = controller.get()
        // switch to the tasks tab and open search, then recreate the activity
        act.findViewById<View>(R.id.tabTasks).performClick()
        act.findViewById<View>(R.id.btnSearch).performClick()
        act.findViewById<EditText>(R.id.searchInput).setText("abc")
        controller.recreate()
        val act2 = controller.get()
        // tasks tab restored: the plain list layout manager is active
        assertTrue(act2.findViewById<RecyclerView>(R.id.recycler)
            .layoutManager is LinearLayoutManager)
        // search bar restored visible with its query, without forcing the IME
        assertEquals(View.VISIBLE, act2.findViewById<View>(R.id.searchRow).visibility)
        assertEquals(View.GONE, act2.findViewById<View>(R.id.titleRow).visibility)
        assertEquals("abc", act2.findViewById<EditText>(R.id.searchInput).text.toString())
    }
}
