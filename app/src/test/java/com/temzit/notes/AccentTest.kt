package com.temzit.notes

import android.content.Context
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Accent palette: values, readable on-accent color, preference round-trip. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccentTest {

    private fun ctx(fresh: Boolean = true): Context {
        val c = RuntimeEnvironment.getApplication()
        if (fresh) c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        return c
    }

    @Test fun defaultsToOrange() {
        val c = ctx()
        assertEquals(Accent.ORANGE, Accent.name(c))
        assertEquals(0xFFFFB300.toInt(), Accent.current(c))
    }

    @Test fun paletteMatchesRequest() {
        assertEquals(0xFF4A78E8.toInt(), Accent.color(Accent.BLUE))
        assertEquals(0xFF20B89A.toInt(), Accent.color(Accent.TURQUOISE))
        assertEquals(0xFFF08080.toInt(), Accent.color(Accent.CORAL))
        assertEquals(0xFFA87950.toInt(), Accent.color(Accent.WOOD))
        assertEquals(0xFF252525.toInt(), Accent.color(Accent.CHARCOAL))
        assertEquals(6, Accent.ALL.size)
    }

    @Test fun onAccentIsReadableBothModes() {
        // dark accents get white content; light accents get near-black
        assertEquals(Color.WHITE, Accent.on(Accent.color(Accent.CHARCOAL)))
        assertEquals(Color.WHITE, Accent.on(Accent.color(Accent.BLUE)))
        assertEquals(Color.WHITE, Accent.on(Accent.color(Accent.WOOD)))
        assertEquals(0xFF1A1A1A.toInt(), Accent.on(Accent.color(Accent.ORANGE)))
        assertEquals(0xFF1A1A1A.toInt(), Accent.on(Accent.color(Accent.TURQUOISE)))
        assertEquals(0xFF1A1A1A.toInt(), Accent.on(Accent.color(Accent.CORAL)))
    }

    @Test fun selectionRoundTrips() {
        val c = ctx()
        c.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("accent", Accent.TURQUOISE).commit()
        assertEquals(Accent.TURQUOISE, Accent.name(c))
        assertEquals(0xFF20B89A.toInt(), Accent.current(c))
    }

    @Test fun checkboxTintFollowsAccent() {
        val c = ctx()
        c.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("accent", Accent.BLUE).commit()
        val tint = Accent.checkboxTint(c)
        assertEquals(0xFF4A78E8.toInt(),
            tint.getColorForState(intArrayOf(android.R.attr.state_checked), 0))
        assertEquals(0xFFC3C8CF.toInt(), tint.getColorForState(intArrayOf(), 0))
    }

    @Test fun highlightIsTranslucentAccent() {
        val c = ctx()
        val h = Accent.highlight(c)
        assertEquals(90, Color.alpha(h))
        assertEquals(0xFF, Color.red(h))
        assertEquals(0xB3, Color.green(h))
        assertEquals(0x00, Color.blue(h))
    }
}
