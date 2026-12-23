package com.temzit.notes

import android.view.MotionEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The drawing page: a stroke must survive the gesture being cancelled. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DrawingTest {

    private fun event(action: Int, x: Float, y: Float, down: Long = 0L, at: Long = 10L): MotionEvent =
        MotionEvent.obtain(down, at, action, x, y, 0)

    @Test
    fun aCancelledGestureKeepsTheInk() {
        val v = DrawingView(RuntimeEnvironment.getApplication())
        assertTrue(v.isBlank())
        v.onTouchEvent(event(MotionEvent.ACTION_DOWN, 10f, 10f))
        v.onTouchEvent(event(MotionEvent.ACTION_MOVE, 60f, 70f))
        // the system took the gesture away (back-swipe, another view)
        v.onTouchEvent(event(MotionEvent.ACTION_CANCEL, 60f, 70f))
        // the page is not empty any more: saving must keep it
        assertFalse(v.isBlank())
    }

    @Test
    fun aFinishedGestureIsKept() {
        val v = DrawingView(RuntimeEnvironment.getApplication())
        v.onTouchEvent(event(MotionEvent.ACTION_DOWN, 5f, 5f))
        v.onTouchEvent(event(MotionEvent.ACTION_MOVE, 40f, 45f))
        v.onTouchEvent(event(MotionEvent.ACTION_UP, 40f, 45f))
        assertFalse(v.isBlank())
        v.undo()
        assertTrue(v.isBlank())
    }
}
