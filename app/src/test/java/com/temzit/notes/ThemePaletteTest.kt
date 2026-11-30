package com.temzit.notes

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** His v48 note-theme palette: exact values, direct (unblended) dark mode,
 *  themed text colors, and readable links on dark surfaces. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemePaletteTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Test fun paletteValuesAreExact() {
        val expect = listOf(
            0xFFF6F0E3 to 0xFF39352C, 0xFFE7EDE2 to 0xFF303B32,
            0xFFE5ECF3 to 0xFF2D3947, 0xFFF2E5E3 to 0xFF423336,
            0xFFECE7F1 to 0xFF393344, 0xFFEFE2D2 to 0xFF403327,
            0xFFEBEAE6 to 0xFF353535, 0xFFF3EEDB to 0xFF403B2C)
        Themes.list.drop(1).forEachIndexed { i, t ->
            assertEquals("light $i", expect[i].first.toInt(), t.bg)
            assertEquals("dark $i", expect[i].second.toInt(), t.bgDark)
        }
    }

    @Test fun dayModeUsesLightBgDirectly() {
        val t = Themes.list[1]
        assertEquals(t.bg, ThemeColors.bgColor(ctx, 1, 0))
        assertEquals(0xFF292929.toInt(), ThemeColors.textPrimary(ctx, 1))
        assertEquals(0xFF77736D.toInt(), ThemeColors.textSecondary(ctx, 1))
        assertEquals(0xFF99948B.toInt(), ThemeColors.textFaint(ctx, 1))
    }

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun nightModeUsesDarkBgDirectlyNotBlended() {
        val t = Themes.list[1]
        assertEquals(t.bgDark, ThemeColors.bgColor(ctx, 1, 0))
        assertEquals(0xFFEAE7E0.toInt(), ThemeColors.textPrimary(ctx, 1))
        assertEquals(0xFFAAA69E.toInt(), ThemeColors.textSecondary(ctx, 1))
        assertEquals(0xFF858178.toInt(), ThemeColors.textFaint(ctx, 1))
    }

    @Test fun defaultThemeKeepsAppColors() {
        assertEquals(7, ThemeColors.bgColor(ctx, Themes.DEFAULT, 7))
        assertEquals(ContextCompat.getColor(ctx, R.color.text_main),
            ThemeColors.textPrimary(ctx, Themes.DEFAULT))
        assertEquals(ContextCompat.getColor(ctx, R.color.text_faint),
            ThemeColors.textFaint(ctx, Themes.DEFAULT))
    }

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun charcoalLinksAreLiftedOnDarkBackground() {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("accent", Accent.CHARCOAL).commit()
        val darkBg = 0xFF151515.toInt()
        val link = Accent.forLinks(ctx, darkBg)
        assertNotEquals(Accent.color(Accent.CHARCOAL), link)
        assertTrue(ColorUtils.calculateContrast(link, darkBg) >= 3.0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun readableAccentsPassThroughUnchanged() {
        val darkBg = 0xFF151515.toInt()
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("accent", Accent.ORANGE).commit()
        assertEquals(Accent.color(Accent.ORANGE), Accent.forLinks(ctx, darkBg))
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("accent", Accent.BLUE).commit()
        assertEquals(Accent.color(Accent.BLUE), Accent.forLinks(ctx, darkBg))
    }

    @Test fun charcoalLinksAreFineOnWhite() {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("accent", Accent.CHARCOAL).commit()
        assertEquals(Accent.color(Accent.CHARCOAL), Accent.forLinks(ctx, 0xFFFFFFFF.toInt()))
    }
}
