package com.temzit.notes

/** Lays chips out in rows so none is ever squeezed: a chip that does not fit
 *  the remaining room moves to the next row at its full width, and its text is
 *  never broken. */
object WeightChips {
    /** Row assignment for [widths] inside [availableWidth], [gap] between
     *  neighbours. Returns the chip indices of each row. */
    fun pack(widths: List<Int>, availableWidth: Int, gap: Int): List<List<Int>> {
        val rows = mutableListOf<List<Int>>()
        var row = mutableListOf<Int>()
        var used = 0
        widths.forEachIndexed { i, w ->
            val need = if (row.isEmpty()) w else gap + w
            if (row.isNotEmpty() && used + need > availableWidth) {
                rows.add(row)
                row = mutableListOf()
                used = 0
            }
            used += if (row.isEmpty()) w else gap + w
            row.add(i)
        }
        if (row.isNotEmpty()) rows.add(row)
        return rows
    }
}
