package com.temzit.notes

/** One styled range inside a text block. kind: "b" bold, "i" italic, "s" strike, "u" underline. */
data class StyleRange(var start: Int, var end: Int, var kind: String)

object InlineStyles {
    const val BOLD = "b"
    const val ITALIC = "i"
    const val STRIKE = "s"
    const val UNDERLINE = "u"

    private fun ofKind(spans: List<StyleRange>, kind: String) =
        spans.filter { it.kind == kind }.sortedBy { it.start }

    /** True when every position in [s, e) is covered by spans of this kind. */
    fun covered(spans: List<StyleRange>, kind: String, s: Int, e: Int): Boolean {
        if (e <= s) return false
        var cur = s
        for (r in ofKind(spans, kind)) {
            if (r.start > cur) break
            if (r.end > cur) cur = r.end
            if (cur >= e) return true
        }
        return cur >= e
    }

    /** Mark [s, e) with the kind, merging with touching ranges of the same kind. */
    fun add(spans: MutableList<StyleRange>, kind: String, s: Int, e: Int) {
        if (e <= s) return
        val merged = mutableListOf<StyleRange>()
        var ns = s
        var ne = e
        for (r in ofKind(spans, kind)) {
            if (r.end < ns || r.start > ne) merged.add(r)
            else { ns = minOf(ns, r.start); ne = maxOf(ne, r.end) }
        }
        spans.removeAll { it.kind == kind }
        merged.add(StyleRange(ns, ne, kind))
        spans.addAll(merged)
    }

    /** Clear the kind from [s, e), splitting ranges that extend past it. */
    fun remove(spans: MutableList<StyleRange>, kind: String, s: Int, e: Int) {
        if (e <= s) return
        val keep = mutableListOf<StyleRange>()
        for (r in ofKind(spans, kind)) {
            if (r.end <= s || r.start >= e) { keep.add(r); continue }
            if (r.start < s) keep.add(StyleRange(r.start, s, kind))
            if (r.end > e) keep.add(StyleRange(e, r.end, kind))
        }
        spans.removeAll { it.kind == kind }
        spans.addAll(keep)
    }

    private val allKinds = listOf(BOLD, ITALIC, STRIKE, UNDERLINE)

    /** Clamps spans to [0, len], drops empty ranges, and merges overlapping ranges per kind. */
    fun normalize(spans: MutableList<StyleRange>, len: Int) {
        val clean = mutableListOf<StyleRange>()
        for (kind in allKinds) {
            val sorted = spans.filter { it.kind == kind }
                .map { StyleRange(it.start.coerceIn(0, len), it.end.coerceIn(0, len), kind) }
                .filter { it.end > it.start }
                .sortedBy { it.start }
            for (r in sorted) {
                val last = clean.lastOrNull()
                if (last != null && last.kind == kind && r.start <= last.end) {
                    last.end = maxOf(last.end, r.end)
                } else {
                    clean.add(r)
                }
            }
        }
        spans.clear()
        spans.addAll(clean)
    }

    fun toggle(spans: MutableList<StyleRange>, kind: String, s: Int, e: Int) {
        if (covered(spans, kind, s, e)) remove(spans, kind, s, e) else add(spans, kind, s, e)
    }

    /** Word boundaries around pos: letters/digits in any script (incl. Arabic). */
    fun wordAround(text: String, pos: Int): Pair<Int, Int> {
        var s = pos.coerceIn(0, text.length)
        var e = s
        while (s > 0 && text[s - 1].isLetterOrDigit()) s--
        while (e < text.length && text[e].isLetterOrDigit()) e++
        return s to e
    }
}
