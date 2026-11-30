package com.temzit.notes

import android.content.Context
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings page flows under Robolectric: the font face chips live on the page
 *  (like the theme chips) and write the "font" preference directly. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsFlowTest {

    private fun launch(font: String?): SettingsActivity {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        p.edit().clear().commit()
        if (font != null) p.edit().putString("font", font).commit()
        return Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
    }

    private fun chip(act: SettingsActivity, id: Int) = act.findViewById<TextView>(id)

    // selected chip = accent fill + readable on-accent text; the text color is
    // the robust signal (the fill is a tinted mutate, so identity checks fail)
    private fun isAccent(act: SettingsActivity, tv: TextView): Boolean =
        tv.currentTextColor == Accent.onAccent(act)

    @Test fun fontChipsReflectStoredChoice() {
        val act = launch(FontScale.FONT_MONO)
        assertFalse(isAccent(act, chip(act, R.id.fontSystem)))
        assertTrue(isAccent(act, chip(act, R.id.fontMono)))
        assertFalse(isAccent(act, chip(act, R.id.fontCustom)))
    }

    @Test fun customFontChipReflectsStoredFile() {
        val act = launch(FontScale.FONT_FILE)
        assertTrue(isAccent(act, chip(act, R.id.fontCustom)))
        assertFalse(isAccent(act, chip(act, R.id.fontSystem)))
    }

    @Test fun fontChipClickSetsPreference() {
        val act = launch(null)
        chip(act, R.id.fontMono).performClick()
        assertEquals(FontScale.FONT_MONO, FontScale.fontName(act))
        assertTrue(isAccent(act, chip(act, R.id.fontMono)))
        chip(act, R.id.fontSystem).performClick()
        assertEquals(FontScale.FONT_DEFAULT, FontScale.fontName(act))
        assertTrue(isAccent(act, chip(act, R.id.fontSystem)))
        assertFalse(isAccent(act, chip(act, R.id.fontMono)))
    }

    @Test fun accentSwatchClickAppliesEverywhere() {
        val act = launch(null)
        val row = act.findViewById<android.widget.LinearLayout>(R.id.accentRow)
        assertEquals(Accent.ALL.size, row.childCount)
        row.getChildAt(1).performClick() // blue
        assertEquals(Accent.BLUE, Accent.name(act))
        val seek = act.findViewById<android.widget.SeekBar>(R.id.fontSeek)
        assertEquals(Accent.color(Accent.BLUE), seek.progressTintList?.defaultColor)
        assertEquals(Accent.color(Accent.BLUE), seek.thumbTintList?.defaultColor)
        // clicking the orange swatch restores the default
        row.getChildAt(0).performClick()
        assertEquals(Accent.ORANGE, Accent.name(act))
    }

    @Test fun fontSliderUpdatesPreviewLiveAndResetRestoresDefault() {
        val act = launch(null)
        val seek = act.findViewById<android.widget.SeekBar>(R.id.fontSeek)
        val label = act.findViewById<TextView>(R.id.fontPct)
        val sample = act.findViewById<TextView>(R.id.fontSample)
        // default state: 100% and the base body size
        assertEquals(100, FontScale.percent(act))
        assertEquals(17f, sample.textSize, 0.01f)
        // dragging the slider updates the sample live
        seek.progress = 140 - FontScale.PCT_MIN
        assertEquals(140, FontScale.percent(act))
        assertEquals("140%", label.text.toString())
        assertEquals(17f * 1.4f, sample.textSize, 0.01f)
        // the reset button restores the 100% default
        act.findViewById<android.widget.ImageButton>(R.id.btnFontReset).performClick()
        assertEquals(100, FontScale.percent(act))
        assertEquals("100%", label.text.toString())
        assertEquals(17f, sample.textSize, 0.01f)
    }

    @Test fun themeChipsStillWork() {
        val act = launch(null)
        chip(act, R.id.themeDark).performClick()
        assertTrue(isAccent(act, chip(act, R.id.themeDark)))
        assertFalse(isAccent(act, chip(act, R.id.themeSystem)))
    }
}
