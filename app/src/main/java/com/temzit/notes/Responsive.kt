package com.temzit.notes

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.ViewGroup

/** Phone vs tablet rules. Phones stay portrait-only with the two-column grid;
 *  tablets (smallest width >= 600dp) may rotate, show more columns and keep
 *  reading screens in a centred column. */
object Responsive {
    const val TABLET_SW_DP = 600

    fun isTablet(ctx: Context): Boolean =
        ctx.resources.configuration.smallestScreenWidthDp >= TABLET_SW_DP

    fun applyOrientation(act: Activity) {
        act.requestedOrientation =
            if (isTablet(act)) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    fun noteColumns(widthDp: Int): Int = (widthDp / 180).coerceIn(2, 6)

    fun taskColumns(widthDp: Int): Int = (widthDp / 400).coerceIn(1, 3)

    fun sidePadding(ctx: Context, maxDp: Int): Int {
        val dm = ctx.resources.displayMetrics
        val extraDp = ctx.resources.configuration.screenWidthDp - maxDp
        return if (extraDp > 0) (extraDp / 2f * dm.density).toInt() else 0
    }

    fun constrain(act: Activity, maxDp: Int = 640) {
        val content = act.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) ?: return
        val pad = sidePadding(act, maxDp)
        content.setPaddingRelative(pad, content.paddingTop, pad, content.paddingBottom)
    }
}
