package com.temzit.notes

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Selecting notes in the list must touch only the selected card (no full rebind),
 *  otherwise the staggered grid reloads every image and the page jumps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SelectionNoShakeTest {
    @Test fun selectingAndClearingNeverRebindsTheWholeList() {
        TestKit.reset(); TestKit.seed()
        val a = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible().get()
        TestKit.settle()
        val rv = a.findViewById<RecyclerView>(R.id.recycler)
        val ad = rv.adapter!!
        var full = 0
        val partial = mutableListOf<Pair<Int, Any?>>()
        ad.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { full++ }
            override fun onItemRangeChanged(start: Int, count: Int, payload: Any?) { partial += start to payload }
        })
        rv.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
        rv.layout(0, 0, 1000, 2000)
        val first = rv.getChildAt(0)
        val second = rv.getChildAt(1)
        first.performLongClick()
        second.performClick()
        second.performClick()
        (ad as NotesAdapter).clearSelection()
        assertEquals("no full refresh", 0, full)
        assertTrue("each change is a single card with a payload", partial.isNotEmpty() && partial.all { it.second != null })
        assertFalse(ad.selecting)
    }
}
