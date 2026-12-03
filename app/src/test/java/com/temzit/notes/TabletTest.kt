package com.temzit.notes

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.View
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TabletRulesTest {
    @Test fun columnRules() {
        assertEquals(2, Responsive.noteColumns(411)); assertEquals(2, Responsive.noteColumns(320))
        assertEquals(4, Responsive.noteColumns(800)); assertEquals(6, Responsive.noteColumns(1280))
        assertEquals(6, Responsive.noteColumns(3000)); assertEquals(3, Responsive.noteColumns(600))
        assertEquals(1, Responsive.taskColumns(411)); assertEquals(2, Responsive.taskColumns(800))
        assertEquals(3, Responsive.taskColumns(1280)); assertEquals(3, Responsive.taskColumns(3000))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PhoneLayoutTest {
    @Test fun phoneIsPortraitLockedWithTwoColumns() {
        TestKit.reset(); TestKit.seed()
        val a = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().get()
        assertFalse(Responsive.isTablet(a))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, a.requestedOrientation)
        val rv = a.findViewById<RecyclerView>(R.id.recycler)
        assertEquals(2, (rv.layoutManager as StaggeredGridLayoutManager).spanCount)
        a.findViewById<View>(R.id.tabTasks).performClick()
        assertTrue(rv.layoutManager !is StaggeredGridLayoutManager)
    }

    @Test fun everyActivityLocksPortraitOnPhone() {
        TestKit.reset()
        for (c in listOf(SettingsActivity::class.java, CategoriesActivity::class.java, BinActivity::class.java, SurfaceEditorActivity::class.java, WelcomeActivity::class.java)) {
            val a = Robolectric.buildActivity(c).create().get()
            assertEquals(c.simpleName, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, a.requestedOrientation)
        }
    }

    @Test fun phoneContentIsNotNarrowed() {
        TestKit.reset()
        val a = Robolectric.buildActivity(SettingsActivity::class.java).create().get()
        assertEquals(0, Responsive.sidePadding(a, 640))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "sw800dp-w800dp-h1280dp-xhdpi")
class TabletPortraitTest {
    @Test fun tabletMayRotateAndUsesFourColumns() {
        TestKit.reset(); TestKit.seed()
        val a = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().get()
        assertTrue(Responsive.isTablet(a))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, a.requestedOrientation)
        val rv = a.findViewById<RecyclerView>(R.id.recycler)
        assertEquals(4, (rv.layoutManager as StaggeredGridLayoutManager).spanCount)
        a.findViewById<View>(R.id.tabTasks).performClick()
        assertEquals(2, (rv.layoutManager as StaggeredGridLayoutManager).spanCount)
    }

    @Test fun settingsAndEditorAreCentred() {
        TestKit.reset()
        val s = Robolectric.buildActivity(SettingsActivity::class.java).create().get()
        val dm = s.resources.displayMetrics
        val pad = s.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).paddingStart
        assertEquals(((800 - 640) / 2f * dm.density).toInt(), pad)
        val e = Robolectric.buildActivity(SurfaceEditorActivity::class.java).create().get()
        val pe = e.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).paddingStart
        assertEquals(((800 - 720) / 2f * dm.density).toInt(), pe)
    }

    @Test fun bottomRowKeepsA560dpColumn() {
        TestKit.reset()
        val a = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().get()
        val row = a.findViewById<View>(R.id.bottomRow)
        val dm = a.resources.displayMetrics
        assertEquals(((16 + (800 - 560) / 2f) * dm.density).toInt(), row.paddingStart)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "sw800dp-w1280dp-h800dp-land-xhdpi")
class TabletLandscapeTest {
    @Test fun landscapeUsesSixColumnsAndThreeTaskColumns() {
        TestKit.reset(); TestKit.seed()
        val a = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().get()
        val rv = a.findViewById<RecyclerView>(R.id.recycler)
        assertEquals(6, (rv.layoutManager as StaggeredGridLayoutManager).spanCount)
        a.findViewById<View>(R.id.tabTasks).performClick()
        assertEquals(3, (rv.layoutManager as StaggeredGridLayoutManager).spanCount)
    }

    @Test fun rotatingDoesNotRecreateAndKeepsUnsavedEditorText() {
        TestKit.reset()
        val c = Robolectric.buildActivity(SurfaceEditorActivity::class.java).create().start().resume()
        val a = c.get()
        a.findViewById<EditText>(R.id.editTitle).setText("unsaved draft text")
        val cfg = Configuration(a.resources.configuration)
        cfg.orientation = Configuration.ORIENTATION_PORTRAIT
        cfg.screenWidthDp = 800; cfg.screenHeightDp = 1280
        c.configurationChange(cfg)
        assertSame(a, c.get())
        assertEquals("unsaved draft text", c.get().findViewById<EditText>(R.id.editTitle).text.toString())
    }

    @Test fun rotatingMainRespinsColumns() {
        TestKit.reset(); TestKit.seed()
        val c = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val a = c.get()
        val cfg = Configuration(a.resources.configuration)
        cfg.orientation = Configuration.ORIENTATION_PORTRAIT
        cfg.screenWidthDp = 800; cfg.screenHeightDp = 1280
        c.configurationChange(cfg)
        assertSame(a, c.get())
        assertEquals(4, (a.findViewById<RecyclerView>(R.id.recycler).layoutManager as StaggeredGridLayoutManager).spanCount)
    }
}
