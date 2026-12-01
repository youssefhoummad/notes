package com.temzit.notes

import android.content.Context
import java.util.Calendar

object Fmt {
    private fun month(ctx: Context, c: Calendar): String =
        ctx.resources.getStringArray(R.array.months)[c.get(Calendar.MONTH)]

    private fun time12(ctx: Context, cal: Calendar): String {
        var h = cal.get(Calendar.HOUR_OF_DAY)
        val suffix = ctx.getString(if (h < 12) R.string.time_am else R.string.time_pm)
        h %= 12; if (h == 0) h = 12
        return "%d:%02d %s".format(h, cal.get(Calendar.MINUTE), suffix)
    }

    private fun time24(cal: Calendar): String =
        "%d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))

    /** Arabic keeps its original look (24h after a date or "yesterday"); English uses 12h AM/PM. */
    private fun timeShort(ctx: Context, cal: Calendar): String =
        if (Lang.isArabic(ctx)) time24(cal) else time12(ctx, cal)

    fun card(ctx: Context, ts: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ts }
        val now = Calendar.getInstance()
        val sameDay = c.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            c.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterday = c.get(Calendar.YEAR) == y.get(Calendar.YEAR) &&
            c.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> time12(ctx, c)
            yesterday -> "${ctx.getString(R.string.yesterday)} ${timeShort(ctx, c)}"
            else -> "${c.get(Calendar.DAY_OF_MONTH)} ${month(ctx, c)}"
        }
    }

    fun editor(ctx: Context, ts: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ts }
        return "${c.get(Calendar.DAY_OF_MONTH)} ${month(ctx, c)} ${timeShort(ctx, c)}"
    }

    fun duration(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }
}
