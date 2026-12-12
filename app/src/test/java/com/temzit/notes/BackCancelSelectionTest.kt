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

/** His rule: with a note selected, the system back button cancels the selection
 *  instead of leaving the screen. The handler used to switch itself off after
 *  the first back press it passed through, so a later selection was left to the
 *  system and the app closed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackCancelSelectionTest {

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible().get()

    private fun selectFirstCard(a: MainActivity): NotesAdapter {
        val rv = a.findViewById<RecyclerView>(R.id.recycler)
        rv.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
        rv.layout(0, 0, 1000, 2000)
        rv.getChildAt(0).performLongClick()
        return rv.adapter as NotesAdapter
    }

    @Test fun backCancelsTheSelectionAndKeepsTheScreen() {
        TestKit.reset(); TestKit.seed()
        val a = open()
        TestKit.settle()
        val ad = selectFirstCard(a)
        assertTrue("a note is selected", ad.selecting)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.selectionBar).visibility)

        a.onBackPressedDispatcher.onBackPressed()

        assertFalse("back clears the selection", ad.selecting)
        assertTrue("the selection bar goes away", a.findViewById<View>(R.id.selectionBar).visibility == View.GONE)
        assertFalse("the screen stays open", a.isFinishing)
    }

    @Test fun aBackPressWithNothingSelectedDoesNotUseUpTheHandler() {
        TestKit.reset(); TestKit.seed()
        val a = open()
        TestKit.settle()
        a.onBackPressedDispatcher.onBackPressed()
        assertTrue("nothing selected: the system takes the press", a.isFinishing)
        assertTrue("the handler stays ready for the next press",
            a.onBackPressedDispatcher.hasEnabledCallbacks())
    }
}
