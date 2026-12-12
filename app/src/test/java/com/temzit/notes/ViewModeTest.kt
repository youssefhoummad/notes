package com.temzit.notes

import android.content.Context
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** His request: a display mode setting - شبكة (the current grid, default) or
 *  قائمة (one full-width card per row). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ViewModeTest {

    @Test
    fun gridIsTheDefault() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        assertEquals(ViewMode.GRID, ViewMode.get(TestKit.app))
        assertFalse(ViewMode.isList(TestKit.app))
    }

    @Test
    fun theChoiceIsRemembered() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        ViewMode.set(TestKit.app, ViewMode.LIST)
        assertTrue(ViewMode.isList(TestKit.app))
        ViewMode.set(TestKit.app, ViewMode.GRID)
        assertFalse(ViewMode.isList(TestKit.app))
        // an unknown stored value falls back to the grid
        TestKit.app.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("viewmode", "carousel").commit()
        assertEquals(ViewMode.GRID, ViewMode.get(TestKit.app))
    }

    @Test
    fun listModeUsesOneColumnAndTheRowLayout() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        TestKit.seed()
        ViewMode.set(TestKit.app, ViewMode.LIST)
        val m = Robolectric.buildActivity(MainActivity::class.java)
            .create().start().resume().visible().get()
        TestKit.settle(800)
        val rv = m.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recycler)
        assertTrue("one column", rv.layoutManager is LinearLayoutManager)
        val adapter = rv.adapter!!
        assertTrue(adapter.itemCount > 0)
        assertEquals("row layout", 1, adapter.getItemViewType(0))
        // and the row really carries the row views
        val vh = adapter.createViewHolder(rv, adapter.getItemViewType(0))
        assertNotNull(vh.itemView.findViewById<View>(R.id.cardTitle))
        assertNotNull(vh.itemView.findViewById<View>(R.id.cardDate))
    }

    @Test
    fun gridModeKeepsTheStaggeredGrid() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        TestKit.seed()
        val m = Robolectric.buildActivity(MainActivity::class.java)
            .create().start().resume().visible().get()
        TestKit.settle(800)
        val rv = m.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recycler)
        assertTrue(rv.layoutManager is StaggeredGridLayoutManager)
        assertEquals("card layout", 0, rv.adapter!!.getItemViewType(0))
    }

    @Test
    fun theSettingsChipsSwitchTheMode() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val a = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume().visible().get()
        TestKit.settle(400)
        a.findViewById<View>(R.id.viewList).performClick()
        assertTrue(ViewMode.isList(a))
        a.findViewById<View>(R.id.viewGrid).performClick()
        assertFalse(ViewMode.isList(a))
    }
}
