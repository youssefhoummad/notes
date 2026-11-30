package com.temzit.notes

import android.text.Editable
import android.text.Spanned
import android.text.style.URLSpan

/**
 * Auto-detected links in body text: http://, https:// and www. URLs get a
 * UI-only URLSpan (tinted via textColorLink, opened with ACTION_VIEW - no
 * INTERNET permission on our side). The spans live only on the rendered
 * Editable: syncSpansFromEditable never reads URLSpan, so the stored data
 * format is untouched. Detection requires a dot in the host, so half-typed
 * prefixes like "www.goo" stay plain while typing.
 */
object LinkSpans {

    private val urlRe = Regex(
        """https?://[^\s"'<>()\[\]{}]*\.[^\s"'<>()\[\]{}]+|www\.[^\s"'<>()\[\]{}]*\.[^\s"'<>()\[\]{}]+""",
        RegexOption.IGNORE_CASE)
    private val trailing = charArrayOf('.', ',', ';', ':', '!', '?', '،', '؛', '؟', '…')

    /** Marker subclass so we only ever remove our own spans. */
    class AutoUrlSpan(url: String) : URLSpan(url)

    fun apply(text: Editable) {
        text.getSpans(0, text.length, AutoUrlSpan::class.java).forEach { text.removeSpan(it) }
        val s = text.toString()
        for (m in urlRe.findAll(s)) {
            val start = m.range.first
            var end = m.range.last + 1
            while (end > start && s[end - 1] in trailing) end--
            if (end <= start) continue
            var url = s.substring(start, end)
            if (url.startsWith("www.", ignoreCase = true)) url = "http://" + url
            text.setSpan(AutoUrlSpan(url), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
