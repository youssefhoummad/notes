package com.temzit.notes

import androidx.core.content.ContextCompat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The popup/dialog surface must follow the theme: white by day, dark at night. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PopupThemeTest {

    @Test fun popupSurfaceIsWhiteInDayMode() {
        val c = RuntimeEnvironment.getApplication()
        assertEquals(0xFFFFFFFF.toInt(), ContextCompat.getColor(c, R.color.popup_bg))
    }

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun popupSurfaceIsDarkInNightMode() {
        val c = RuntimeEnvironment.getApplication()
        assertEquals(0xFF2A2A2A.toInt(), ContextCompat.getColor(c, R.color.popup_bg))
    }
}
