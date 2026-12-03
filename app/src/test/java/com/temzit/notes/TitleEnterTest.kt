package com.temzit.notes

import android.content.Intent
import android.os.Looper
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Enter in the title moves the cursor to the first body line, whichever way
 *  the IME delivers it (key event, action button, or a committed newline). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TitleEnterTest {

    private lateinit var act: SurfaceEditorActivity

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.deleteDatabase("notes3.db")
        val ctrl = Robolectric.buildActivity(SurfaceEditorActivity::class.java, Intent(ctx, SurfaceEditorActivity::class.java)).setup()
        act = ctrl.get()
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (try { act.note; true } catch (_: UninitializedPropertyAccessException) { false }) break
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun title(): EditText = act.findViewById(R.id.editTitle)

    private fun bodyFocused(): Boolean = act.findViewById<android.view.View>(R.id.surface).isFocused

    @Test fun newlineCommitInTitleMovesFocusToBodyAndKeepsTextClean() {
        title().requestFocus()
        title().setText("العنوان")
        settle()
        val ic = title().onCreateInputConnection(EditorInfo())!!
        ic.commitText("\n", 1)
        settle()
        assertTrue(bodyFocused())
        assertFalse(title().text.toString().contains('\n'))
        assertEquals("العنوان", act.note.title)
    }

    @Test fun imeActionNextInTitleMovesFocusToBody() {
        title().requestFocus()
        title().setText("عنوان آخر")
        settle()
        val ic = title().onCreateInputConnection(EditorInfo())!!
        ic.performEditorAction(EditorInfo.IME_ACTION_NEXT)
        settle()
        assertTrue(bodyFocused())
    }
}
