package com.temzit.notes

import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A note created while a category chip is selected starts in that category. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CategoryFlowTest {

    private lateinit var act: MainActivity
    private var catId = 0L

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        resetDbSingleton()
        ctx.deleteDatabase("notes3.db")
        catId = Db.get(ctx).addCategory("عمل")
        act = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settleUntil { chipWithText("عمل") != null }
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

    private fun chipWithText(t: String): TextView? {
        val row = act.findViewById<LinearLayout>(R.id.chipsRow)
        for (i in 0 until row.childCount) {
            val tv = row.getChildAt(i) as? TextView ?: continue
            if (tv.text.toString() == t) return tv
        }
        return null
    }

    private fun firstNoteCategory(): Long? {
        val notes = Db.get(act).listNotes(null, null)
        return notes.firstOrNull()?.categoryId
    }

    @Test fun newNoteTakesTheSelectedCategory() {
        chipWithText("عمل")!!.performClick()
        act.findViewById<View>(R.id.fab).performClick()
        settleUntil { firstNoteCategory() != null }
        assertEquals(catId, firstNoteCategory())
    }

    @Test fun newNoteWithoutAFilterStaysUncategorized() {
        act.findViewById<View>(R.id.fab).performClick()
        settleUntil { firstNoteCategory() != null }
        assertEquals(0L, firstNoteCategory())
    }
}
