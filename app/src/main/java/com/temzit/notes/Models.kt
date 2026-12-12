package com.temzit.notes

import org.json.JSONArray
import org.json.JSONObject

data class CheckItem(var text: String, var done: Boolean)

sealed class Block {
    data class Text(
        var text: String,
        var heading: Int = 0, // 0 = normal, 1..3 = heading level
        var bold: Boolean = false,
        var italic: Boolean = false,
        var strike: Boolean = false,
        var spans: MutableList<StyleRange> = mutableListOf(),
        var quote: Boolean = false
    ) : Block()

    data class Image(var path: String, var drawing: Boolean = false, var size: Int = 0) : Block()
    data class Audio(var path: String, var durationMs: Long = 0) : Block()

    /** kind: KIND_CHECK (checkboxes), KIND_BULLET, KIND_NUMBER */
    data class Checklist(var items: MutableList<CheckItem>, var kind: Int = KIND_CHECK) : Block() {
        companion object {
            const val KIND_CHECK = 0
            const val KIND_BULLET = 1
            const val KIND_NUMBER = 2
        }
    }

    fun hasContent(): Boolean = when (this) {
        is Text -> text.isNotBlank()
        is Image -> path.isNotBlank()
        is Audio -> path.isNotBlank()
        is Checklist -> items.any { it.text.isNotBlank() }
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        when (this) {
            is Text -> {
                o.put("t", "text"); o.put("text", text)
                if (heading > 0) o.put("h", heading)
                if (bold) o.put("b", true)
                if (italic) o.put("i", true)
                if (strike) o.put("s", true)
                if (quote) o.put("q", true)
                if (spans.isNotEmpty()) {
                    val a = JSONArray()
                    spans.forEach { a.put(JSONArray().put(it.start).put(it.end).put(it.kind)) }
                    o.put("sp", a)
                }
            }
            is Image -> { o.put("t", "image"); o.put("path", path); if (drawing) o.put("draw", true); if (size != 0) o.put("sz", size) }
            is Audio -> { o.put("t", "audio"); o.put("path", path); o.put("dur", durationMs) }
            is Checklist -> {
                o.put("t", "checklist")
                if (kind != Checklist.KIND_CHECK) o.put("k", kind)
                val a = JSONArray()
                items.forEach { a.put(JSONObject().put("x", it.text).put("d", it.done)) }
                o.put("items", a)
            }
        }
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): Block? = when (o.optString("t")) {
            "text" -> {
                val hv = o.opt("h")
                val heading = when (hv) {
                    is Boolean -> if (hv) 1 else 0
                    is Number -> hv.toInt().coerceIn(0, 3)
                    else -> 0
                }
                val t = Text(
                    o.optString("text"), heading, o.optBoolean("b"),
                    o.optBoolean("i"), o.optBoolean("s")
                )
                t.quote = o.optBoolean("q")
                val a = o.optJSONArray("sp")
                if (a != null) for (i in 0 until a.length()) {
                    val r = a.optJSONArray(i) ?: continue
                    if (r.length() >= 3) t.spans.add(StyleRange(r.optInt(0), r.optInt(1), r.optString(2)))
                }
                t
            }
            "image" -> Image(o.optString("path"), o.optBoolean("draw"), o.optInt("sz"))
            "audio" -> Audio(o.optString("path"), o.optLong("dur"))
            "checklist" -> {
                val a = o.optJSONArray("items") ?: JSONArray()
                val list = mutableListOf<CheckItem>()
                for (i in 0 until a.length()) {
                    val it = a.optJSONObject(i) ?: continue
                    list.add(CheckItem(it.optString("x"), it.optBoolean("d")))
                }
                Checklist(list, o.optInt("k", Checklist.KIND_CHECK).coerceIn(0, 2))
            }
            else -> null
        }
    }
}

/** Pin rules, shared by the note menu and the multi-select bar. */
object NotePins {
    /** What a pin action does to this selection: pin everything unless every
     *  note in it is already pinned, in which case it unpins them. */
    fun targetState(notes: List<Note>): Boolean = notes.any { !it.pinned }

    /** Apply [targetState] to [notes] and return the state that was set. */
    fun apply(db: Db, notes: List<Note>): Boolean {
        val pin = targetState(notes)
        notes.forEach {
            it.pinned = pin
            db.updateNote(it)
        }
        return pin
    }
}

/** List order rules. */
object NoteOrder {
    /** Pinned notes first; each group keeps the order it came in (updated DESC). */
    fun pinnedFirst(notes: List<Note>): List<Note> =
        notes.sortedWith(compareByDescending { it.pinned })
}

// Per-note appearance themes. index 0 = the app default background.
// frame == 0 means no frame; a framed theme draws a subtle rounded border
// inside the editor edges in a darker tone of the theme color.
object Themes {
    class T(val bg: Int, val bgDark: Int)
    const val DEFAULT = 0
    // his palette (v48): light bg + dedicated dark bg (used directly, not dimmed)
    val list = listOf(
        T(0, 0),                                    // default (follows app background)
        T(0xFFF6F0E3.toInt(), 0xFF39352C.toInt()),  // عاجي ورقي
        T(0xFFE7EDE2.toInt(), 0xFF303B32.toInt()),  // أخضر مريمي
        T(0xFFE5ECF3.toInt(), 0xFF2D3947.toInt()),  // أزرق ضبابي
        T(0xFFF2E5E3.toInt(), 0xFF423336.toInt()),  // وردي ترابي
        T(0xFFECE7F1.toInt(), 0xFF393344.toInt()),  // أرجواني هادئ
        T(0xFFEFE2D2.toInt(), 0xFF403327.toInt()),  // خشبي طبيعي
        T(0xFFEBEAE6.toInt(), 0xFF353535.toInt()),  // رمادي دافئ
        T(0xFFF3EEDB.toInt(), 0xFF403B2C.toInt())   // أصفر كريمي
    )
    fun of(i: Int): T = list.getOrElse(i) { list[DEFAULT] }

    /** v48 palette remap: old stored index -> nearest new family, so existing
     *  notes keep their color family instead of turning odd */
    val V48_REMAP = mapOf(1 to 1, 2 to 4, 3 to 2, 4 to 3, 5 to 6, 6 to 8, 7 to 5)
}

data class Note(
    var id: Long = 0,
    var title: String = "",
    var blocks: MutableList<Block> = mutableListOf(),
    var categoryId: Long = 0,
    var created: Long = System.currentTimeMillis(),
    var updated: Long = System.currentTimeMillis(),
    var type: Int = TYPE_NOTE,
    var theme: Int = 0,
    var deletedAt: Long = 0, // 0 = active; otherwise epoch ms when it entered the bin
    var pinned: Boolean = false // pinned notes stay at the top of the notes list
) {
    fun blocksJson(): String {
        val a = JSONArray()
        blocks.forEach { a.put(it.toJson()) }
        return a.toString()
    }

    fun isEmpty(): Boolean = title.isBlank() && theme == 0 && blocks.none { it.hasContent() }

    fun charCount(): Int {
        var n = 0
        blocks.forEach { b ->
            when (b) {
                is Block.Text -> n += b.text.length
                is Block.Checklist -> b.items.forEach { n += it.text.length }
                else -> {}
            }
        }
        return n
    }

    fun firstImage(): String? = blocks.filterIsInstance<Block.Image>().firstOrNull()?.path

    fun preview(): String {
        val sb = StringBuilder()
        for (b in blocks) {
            when (b) {
                is Block.Text -> if (b.text.isNotBlank()) { if (sb.isNotEmpty()) sb.append('\n'); sb.append(b.text.trim()) }
                is Block.Checklist -> {
                    var shown = 0
                    b.items.forEachIndexed { i, it ->
                        if (it.text.isNotBlank() && shown < 6) {
                            if (sb.isNotEmpty()) sb.append('\n')
                            when (b.kind) {
                                Block.Checklist.KIND_BULLET -> sb.append("• ")
                                Block.Checklist.KIND_NUMBER -> sb.append(i + 1).append(". ")
                                else -> sb.append(if (it.done) "☑ " else "☐ ")
                            }
                            sb.append(it.text)
                            shown++
                        }
                    }
                }
                else -> {}
            }
            if (sb.length > 400) break
        }
        return sb.toString()
    }

    fun checklistItems(): List<CheckItem> =
        blocks.filterIsInstance<Block.Checklist>().flatMap { it.items }

    fun hasChecklist(): Boolean = blocks.any { it is Block.Checklist && it.items.any { i -> i.text.isNotBlank() } }

    /** True when the note has at least one real item and every item is done. */
    fun isComplete(): Boolean {
        val items = checklistItems().filter { it.text.isNotBlank() }
        return items.isNotEmpty() && items.all { it.done }
    }

    fun checklistStats(): Pair<Int, Int> {
        val items = checklistItems()
        return items.count { it.done } to items.size
    }

    companion object {
        const val TYPE_NOTE = 0
        const val TYPE_TASK = 1

        /**
         * Merge consecutive plain-text blocks (no heading, same block-level
         * styles) into one block joined by a blank line, so imported notes
         * behave like freshly typed ones: one selectable text area per run
         * of paragraphs. Inline style ranges are re-offset. Headings,
         * checklists, images and audio are never merged. Idempotent.
         */
        fun mergePlainTextBlocks(blocks: List<Block>): MutableList<Block> {
            val out = mutableListOf<Block>()
            for (b in blocks) {
                val last = out.lastOrNull()
                if (b is Block.Text && b.heading == 0 && last is Block.Text && last.heading == 0
                    && last.bold == b.bold && last.italic == b.italic && last.strike == b.strike
                    && last.quote == b.quote
                ) {
                    val off = last.text.length + 2
                    b.spans.forEach { last.spans.add(StyleRange(it.start + off, it.end + off, it.kind)) }
                    last.text = last.text + "\n\n" + b.text
                } else {
                    out.add(b)
                }
            }
            return out
        }

        /** Migration heuristic: a note whose only content is checkbox items becomes a task. */
        fun suggestType(blocks: List<Block>): Int {
            val hasChecklist = blocks.any { it is Block.Checklist && it.kind == Block.Checklist.KIND_CHECK && it.items.any { i -> i.text.isNotBlank() } }
            val hasOther = blocks.any {
                when (it) {
                    is Block.Text -> it.text.isNotBlank()
                    is Block.Image -> true
                    is Block.Audio -> true
                    is Block.Checklist -> false
                }
            }
            return if (hasChecklist && !hasOther) TYPE_TASK else TYPE_NOTE
        }

        fun parseBlocks(json: String): MutableList<Block> {
            val out = mutableListOf<Block>()
            try {
                val a = JSONArray(json)
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    Block.fromJson(o)?.let { out.add(it) }
                }
            } catch (_: Exception) {}
            return out
        }
    }
}
