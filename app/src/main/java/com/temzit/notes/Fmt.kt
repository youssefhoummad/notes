package com.temzit.notes

import java.util.Calendar

object Fmt {
    private val months = arrayOf(
        "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
        "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
    )

    private fun time12(cal: Calendar): String {
        var h = cal.get(Calendar.HOUR_OF_DAY)
        val suffix = if (h < 12) "ص" else "م"
        h %= 12; if (h == 0) h = 12
        return "%d:%02d %s".format(h, cal.get(Calendar.MINUTE), suffix)
    }

    private fun time24(cal: Calendar): String =
        "%d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))

    /** Card date: today -> "9:12 م", yesterday -> "أمس 9:12 م", older -> "5 نوفمبر" */
    fun card(ts: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ts }
        val now = Calendar.getInstance()
        val sameDay = c.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            c.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterday = c.get(Calendar.YEAR) == y.get(Calendar.YEAR) &&
            c.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> time12(c)
            yesterday -> "أمس ${time24(c)}"
            else -> "${c.get(Calendar.DAY_OF_MONTH)} ${months[c.get(Calendar.MONTH)]}"
        }
    }

    /** Editor meta date: "26 نوفمبر 4:09" */
    fun editor(ts: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ts }
        return "${c.get(Calendar.DAY_OF_MONTH)} ${months[c.get(Calendar.MONTH)]} ${time24(c)}"
    }

    fun duration(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }
}
