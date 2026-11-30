package com.temzit.notes

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Launcher icon variants: six activity-aliases, exactly one enabled. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IconAliasTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private val aliases = mapOf(
        Accent.ORANGE to ".icon.AliasOrange", Accent.BLUE to ".icon.AliasBlue",
        Accent.TURQUOISE to ".icon.AliasTurquoise", Accent.CORAL to ".icon.AliasCoral",
        Accent.WOOD to ".icon.AliasWood", Accent.CHARCOAL to ".icon.AliasCharcoal")

    @Before
    fun reset() {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun component(short: String) = ComponentName(ctx.packageName, ctx.packageName + short)

    private fun enabled(short: String): Boolean =
        ctx.packageManager.getActivityInfo(component(short),
            PackageManager.MATCH_DISABLED_COMPONENTS).enabled

    @Test fun sixAliasesExistAndTargetMain() {
        aliases.forEach { (_, short) ->
            val info = ctx.packageManager.getActivityInfo(
                component(short), PackageManager.MATCH_DISABLED_COMPONENTS)
            assertEquals("com.temzit.notes.MainActivity", info.targetActivity)
        }
    }

    @Test fun manifestEnablesOnlyTheOrangeAlias() {
        aliases.forEach { (name, short) ->
            if (name == Accent.ORANGE) assertTrue(enabled(short))
            else assertFalse("$name should start disabled", enabled(short))
        }
        // MainActivity itself carries no launcher icon of its own anymore
        assertEquals(Accent.ORANGE, IconSwitch.current(ctx))
    }

    @Test fun switchLeavesExactlyOneAliasEnabled() {
        IconSwitch.apply(ctx, Accent.BLUE)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            ctx.packageManager.getComponentEnabledSetting(component(aliases.getValue(Accent.BLUE))))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            ctx.packageManager.getComponentEnabledSetting(component(aliases.getValue(Accent.ORANGE))))
        assertEquals(Accent.BLUE, IconSwitch.current(ctx))
        // switching back restores orange
        IconSwitch.apply(ctx, Accent.ORANGE)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            ctx.packageManager.getComponentEnabledSetting(component(aliases.getValue(Accent.ORANGE))))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            ctx.packageManager.getComponentEnabledSetting(component(aliases.getValue(Accent.BLUE))))
    }
}
