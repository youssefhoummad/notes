package com.temzit.notes

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Markdown {

    private val audioExts = setOf("m4a", "aac", "mp3", "ogg", "wav", "amr", "3gp", "opus", "flac")
    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    // ---------- export ----------

    fun export(ctx: Context, notes: List<Note>, treeUri: Uri): Boolean {
        return try {
            val root = DocumentFile.fromTreeUri(ctx, treeUri) ?: return false
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            val outDir = root.createDirectory(ctx.getString(R.string.export_dir_prefix) + stamp) ?: return false
            val mediaDir = outDir.createDirectory("media")
            for (n in notes) {
                val base = sanitize(n.title.ifBlank { ctx.getString(R.string.untitled_note) }) + "-" + n.id
                val f = outDir.createFile("text/markdown", "$base.md") ?: continue
                ctx.contentResolver.openOutputStream(f.uri, "wt")?.use { os ->
                    os.write(toMarkdown(n, ctx.getString(R.string.audio_clip)).toByteArray(Charsets.UTF_8))
                }
                // copy referenced media
                n.blocks.forEach { b ->
                    val name = when (b) {
                        is Block.Image -> b.path
                        is Block.Audio -> b.path
                        else -> null
                    }
                    if (name != null && mediaDir != null) {
                        val src = MediaFiles.file(ctx, name)
                        if (src.exists()) {
                            val mime = when (name.substringAfterLast('.').lowercase()) {
                                "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"
                                "webp" -> "image/webp"; "gif" -> "image/gif"
                                "m4a" -> "audio/mp4"; "mp3" -> "audio/mpeg"
                                else -> "application/octet-stream"
                            }
                            val dst = mediaDir.createFile(mime, name)
                            if (dst != null) {
                                ctx.contentResolver.openOutputStream(dst.uri, "wt")?.use { os ->
                                    src.inputStream().use { it.copyTo(os) }
                                }
                            }
                        }
                    }
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }


    /** Renders plain text together with its inline [StyleRange] spans into valid Markdown. */
    fun spansToMarkdown(text: String, spans: List<StyleRange>): String {
        if (text.isEmpty() || spans.isEmpty()) return text
        val len = text.length
        val cleanSpans = spans.map {
            StyleRange(it.start.coerceIn(0, len), it.end.coerceIn(0, len), it.kind)
        }.filter { it.end > it.start }
        if (cleanSpans.isEmpty()) return text

        val cuts = sortedSetOf(0, len)
        cleanSpans.forEach { cuts.add(it.start); cuts.add(it.end) }
        val points = cuts.toList()
        val sb = StringBuilder()

        for (i in 0 until points.size - 1) {
            val a = points[i]
            val z = points[i + 1]
            val seg = text.substring(a, z)
            if (seg.isEmpty()) continue

            val active = cleanSpans.filter { it.start <= a && it.end >= z }.map { it.kind }.toSet()
            if (active.isEmpty()) {
                sb.append(seg)
                continue
            }

            // Apply styles per line so newlines stay outside inline markers
            val lines = seg.split('\n')
            lines.forEachIndexed { li, line ->
                if (li > 0) sb.append('\n')
                val leadWs = line.takeWhile { it == ' ' || it == '\t' }
                val trailWs = line.takeLastWhile { it == ' ' || it == '\t' }
                val core = if (leadWs.length + trailWs.length >= line.length) ""
                    else line.substring(leadWs.length, line.length - trailWs.length)
                if (core.isEmpty()) {
                    sb.append(line)
                } else {
                    var styled = core
                    if (InlineStyles.UNDERLINE in active) styled = "<u>$styled</u>"
                    if (InlineStyles.STRIKE in active) styled = "~~$styled~~"
                    if (InlineStyles.ITALIC in active) styled = "*$styled*"
                    if (InlineStyles.BOLD in active) styled = "**$styled**"
                    sb.append(leadWs).append(styled).append(trailWs)
                }
            }
        }
        return sb.toString()
    }

    fun toMarkdown(n: Note, audioLabel: String = "تسجيل صوتي"): String {
        val sb = StringBuilder()
        if (n.title.isNotBlank()) sb.append("# ").append(n.title.trim()).append("\n\n")
        for (b in n.blocks) {
            when (b) {
                is Block.Text -> {
                    if (b.text.isBlank()) continue
                    var t = spansToMarkdown(b.text, b.spans).trim()
                    if (b.bold && !InlineStyles.covered(b.spans, InlineStyles.BOLD, 0, b.text.length)) t = "**$t**"
                    if (b.italic && !InlineStyles.covered(b.spans, InlineStyles.ITALIC, 0, b.text.length)) t = "*$t*"
                    if (b.strike && !InlineStyles.covered(b.spans, InlineStyles.STRIKE, 0, b.text.length)) t = "~~$t~~"
                    if (b.heading > 0) t = "${"#".repeat(b.heading)} $t"
                    if (b.quote) t = t.lines().joinToString("\n") { "> $it" }
                    sb.append(t).append("\n\n")
                }
                is Block.Image -> sb.append("![](media/").append(b.path).append(")\n\n")
                is Block.Audio -> sb.append("[").append(audioLabel).append("](media/").append(b.path).append(")\n\n")
                is Block.Checklist -> {
                    b.items.forEachIndexed { i, it ->
                        when (b.kind) {
                            Block.Checklist.KIND_BULLET -> sb.append("- ").append(it.text)
                            Block.Checklist.KIND_NUMBER -> sb.append("${i + 1}. ").append(it.text)
                            else -> sb.append(if (it.done) "- [x] " else "- [ ] ").append(it.text)
                        }
                        sb.append('\n')
                    }
                    sb.append('\n')
                }
            }
        }
        return sb.toString()
    }

    private fun sanitize(s: String): String =
        s.trim().replace(Regex("[\\\\/:*?\"<>|]"), "-").take(60).ifBlank { "note" }

    // ---------- import ----------

    fun import(ctx: Context, treeUri: Uri, db: Db): Int {
        val root = DocumentFile.fromTreeUri(ctx, treeUri) ?: return 0
        val mdFiles = mutableListOf<DocumentFile>()
        collectMd(root, mdFiles)
        var count = 0
        for (f in mdFiles) {
            try {
                val text = ctx.contentResolver.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: continue
                val parent = f.parentFile
                val note = parse(ctx, text, parent, f.name ?: ctx.getString(R.string.untitled_note))
                if (!note.isEmpty()) {
                    db.insertNote(note)
                    count++
                }
            } catch (_: Exception) {}
        }
        return count
    }

    private fun collectMd(dir: DocumentFile, out: MutableList<DocumentFile>) {
        for (f in dir.listFiles()) {
            if (f.isDirectory) collectMd(f, out)
            else if (f.name?.lowercase()?.endsWith(".md") == true) out.add(f)
        }
    }

    private fun findRelative(root: DocumentFile?, rel: String): DocumentFile? {
        var cur = root ?: return null
        val clean = Uri.decode(rel).replace('\\', '/')
        for (seg in clean.split('/')) {
            if (seg.isBlank() || seg == ".") continue
            if (seg == "..") { cur = cur.parentFile ?: return null; continue }
            cur = cur.findFile(seg) ?: return null
        }
        return if (cur.isFile) cur else null
    }

    private val imgRegex = Regex("!\\[[^]]*]\\(([^)]+)\\)")
    private val linkRegex = Regex("\\[[^]]*]\\(([^)]+)\\)")

    data class Frontmatter(val bodyStart: Int, val title: String?, val created: Long?, val modified: Long?)

    /** Reads a leading "---" frontmatter block. bodyStart is the first body line
     *  (0 when there is no frontmatter). Only title/created/modified are read. */
    // ---------- paste ----------

    private val boldItalicRe = Regex("\\*\\*\\*(.+?)\\*\\*\\*")
    private val boldRe = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__")
    private val strikeRe = Regex("~~(.+?)~~")
    private val underlineRe = Regex("<u>(.+?)</u>", RegexOption.IGNORE_CASE)
    private val italicRe = Regex("(?<!\\*)\\*(?!\\*|\\s)(.+?)(?<!\\s|\\*)\\*(?!\\*)")

    /** Converts inline markdown (**, ~~, *) into plain text + style spans. */
    fun inlineToSpans(text: String): Pair<String, MutableList<StyleRange>> {
        val spans = mutableListOf<StyleRange>()
        var s = text

        fun applyRule(regex: Regex, kinds: List<String>) {
            var m = regex.find(s)
            while (m != null) {
                val inner = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: ""
                val start = m.range.first
                val end = m.range.last + 1
                val openLen = s.indexOf(inner, start) - start
                val closeStart = start + openLen + inner.length
                val closeLen = end - closeStart

                s = s.substring(0, start) + inner + s.substring(end)

                fun shift(pos: Int): Int = when {
                    pos <= start -> pos
                    pos <= start + openLen -> start
                    pos <= closeStart -> pos - openLen
                    pos <= end -> start + inner.length
                    else -> pos - openLen - closeLen
                }

                spans.forEach { sp ->
                    sp.start = shift(sp.start)
                    sp.end = shift(sp.end)
                }
                kinds.forEach { k -> spans.add(StyleRange(start, start + inner.length, k)) }
                m = regex.find(s, start + inner.length)
            }
        }

        applyRule(boldItalicRe, listOf(InlineStyles.BOLD, InlineStyles.ITALIC))
        applyRule(boldRe, listOf(InlineStyles.BOLD))
        applyRule(strikeRe, listOf(InlineStyles.STRIKE))
        applyRule(underlineRe, listOf(InlineStyles.UNDERLINE))
        applyRule(italicRe, listOf(InlineStyles.ITALIC))
        InlineStyles.normalize(spans, s.length)
        return s to spans
    }

    /** True when a clipboard text carries markdown syntax worth converting. */
    fun looksLikeMarkdown(text: String): Boolean {
        if (text.contains("**") || text.contains("~~") || text.contains("__") ||
            text.contains("<u>", ignoreCase = true)
        ) return true
        for (line in text.lines()) {
            val t = line.trim()
            if (t.matches(Regex("#{1,3} .*"))) return true
            if (t == ">" || t.startsWith("> ")) return true
            if (t.matches(Regex("[-*] \\[[ xX]].*"))) return true
            if (t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ")) return true
            if (t.matches(Regex("\\d+\\. .*"))) return true
        }
        return italicRe.containsMatchIn(text)
    }

    /**
     * Parses pasted markdown into blocks, like the file importer but without a
     * title, frontmatter, or media files (a paste has none). Inline styles are
     * converted to spans; checklist items carry no spans, so their markers are
     * simply stripped.
     */
    fun parseForPaste(text: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val para = StringBuilder()
        val qpara = StringBuilder()
        fun flushPara() {
            val t = para.toString().trim()
            if (t.isNotEmpty()) {
                val (clean, spans) = inlineToSpans(t)
                blocks.add(Block.Text(clean, spans = spans))
            }
            para.clear()
        }
        // a run of "> " lines becomes one quote block; "> ## x" keeps its heading
        fun flushQuote() {
            val t = qpara.toString().trim()
            if (t.isNotEmpty()) {
                var lvl = 0
                var body = t
                val nl = t.indexOf('\n')
                val firstLine = if (nl >= 0) t.substring(0, nl) else t
                val rest = if (nl >= 0) t.substring(nl) else ""
                val hm = Regex("^#{1,3} (.*)$").find(firstLine)
                if (hm != null) { lvl = firstLine.takeWhile { it == '#' }.length; body = hm.groupValues[1] + rest }
                val (clean, spans) = inlineToSpans(body)
                blocks.add(Block.Text(clean, heading = lvl, spans = spans, quote = true))
            }
            qpara.clear()
        }
        for (raw in text.lines()) {
            val line = raw.trimEnd()
            val trimmed = line.trim()
            val isQuote = trimmed == ">" || trimmed.startsWith("> ")
            if (!isQuote) flushQuote()
            when {
                isQuote -> {
                    flushPara()
                    if (qpara.isNotEmpty()) qpara.append('\n')
                    qpara.append(trimmed.removePrefix(">").trim())
                }
                trimmed.matches(Regex("#{1,3} .*")) -> {
                    flushPara()
                    val lvl = trimmed.takeWhile { it == '#' }.length
                    val (clean, spans) = inlineToSpans(trimmed.drop(lvl + 1).trim())
                    blocks.add(Block.Text(clean, heading = lvl, spans = spans))
                }
                trimmed.matches(Regex("[-*] \\[[ xX]].*")) -> {
                    flushPara()
                    val done = trimmed[3] == 'x' || trimmed[3] == 'X'
                    val itemText = inlineToSpans(trimmed.substring(5).trim()).first
                    val last = blocks.lastOrNull()
                    if (last is Block.Checklist && last.kind == Block.Checklist.KIND_CHECK) last.items.add(CheckItem(itemText, done))
                    else blocks.add(Block.Checklist(mutableListOf(CheckItem(itemText, done))))
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> {
                    flushPara()
                    val itemText = inlineToSpans(trimmed.substring(2).trim()).first
                    val last = blocks.lastOrNull()
                    if (last is Block.Checklist && last.kind == Block.Checklist.KIND_BULLET) last.items.add(CheckItem(itemText, false))
                    else blocks.add(Block.Checklist(mutableListOf(CheckItem(itemText, false)), Block.Checklist.KIND_BULLET))
                }
                trimmed.matches(Regex("\\d+\\. .*")) -> {
                    flushPara()
                    val itemText = inlineToSpans(trimmed.replaceFirst(Regex("^\\d+\\. "), "").trim()).first
                    val last = blocks.lastOrNull()
                    if (last is Block.Checklist && last.kind == Block.Checklist.KIND_NUMBER) last.items.add(CheckItem(itemText, false))
                    else blocks.add(Block.Checklist(mutableListOf(CheckItem(itemText, false)), Block.Checklist.KIND_NUMBER))
                }
                trimmed.isEmpty() -> { flushPara() }
                else -> {
                    if (para.isNotEmpty()) para.append('\n')
                    para.append(line)
                }
            }
        }
        flushPara()
        flushQuote()
        return blocks
    }

    private fun audioDurationMs(ctx: Context, fileName: String): Long {
        return try {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(MediaFiles.file(ctx, fileName).absolutePath)
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                mmr.release()
            }
        } catch (_: Exception) {
            0L
        }
    }

    fun splitFrontmatter(lines: List<String>): Frontmatter {
        if (lines.firstOrNull()?.trim() != "---") return Frontmatter(0, null, null, null)
        var endIdx = -1
        for (i in 1 until minOf(lines.size, 41)) {
            if (lines[i].trim() == "---") { endIdx = i; break }
        }
        if (endIdx <= 0) return Frontmatter(0, null, null, null)
        var title: String? = null
        var created: Long? = null
        var modified: Long? = null
        for (i in 1 until endIdx) {
            val l = lines[i]
            val ci = l.indexOf(':')
            if (ci <= 0) continue
            val value = l.substring(ci + 1).trim()
            when (l.substring(0, ci).trim().lowercase()) {
                "title" -> if (value.isNotEmpty()) title = value
                "created" -> created = value.toLongOrNull()
                "modified" -> modified = value.toLongOrNull()
            }
        }
        return Frontmatter(endIdx + 1, title, created, modified)
    }

    private fun parse(ctx: Context, text: String, parent: DocumentFile?, fallbackName: String): Note {
        val note = Note()
        note.title = fallbackName.removeSuffix(".md")
        // A leading "---" frontmatter block (title/created/modified, as written
        // by some notes apps' markdown export) maps onto the note's own fields
        // instead of becoming body text.
        val lines = text.lines()
        var titleFromContent = false
        val fm = splitFrontmatter(lines)
        fm.title?.let { note.title = it }
        fm.created?.let { note.created = it }
        fm.modified?.let { note.updated = it }
        val blocks = mutableListOf<Block>()
        val para = StringBuilder()

        fun flushPara() {
            val t = para.toString().trim()
            if (t.isNotEmpty()) {
                val (clean, spans) = inlineToSpans(t)
                blocks.add(Block.Text(clean, spans = spans))
            }
            para.clear()
        }
        val qpara = StringBuilder()
        fun flushQuote() {
            val t = qpara.toString().trim()
            if (t.isNotEmpty()) {
                var lvl = 0
                var body = t
                val nl = t.indexOf('\n')
                val firstLine = if (nl >= 0) t.substring(0, nl) else t
                val rest = if (nl >= 0) t.substring(nl) else ""
                val hm = Regex("^#{1,3} (.*)$").find(firstLine)
                if (hm != null) { lvl = firstLine.takeWhile { it == '#' }.length; body = hm.groupValues[1] + rest }
                val (clean, spans) = inlineToSpans(body.trim())
                blocks.add(Block.Text(clean, heading = lvl, spans = spans, quote = true))
            }
            qpara.clear()
        }
        fun importMedia(rel: String): String? {
            val doc = findRelative(parent, rel) ?: return null
            return MediaFiles.import(ctx, doc.uri)
        }

        for (raw in lines.subList(fm.bodyStart, lines.size)) {
            val line = raw.trimEnd()
            val trimmed = line.trim()
            val isQuote = trimmed == ">" || trimmed.startsWith("> ")
            if (!isQuote) flushQuote()
            when {
                isQuote -> {
                    flushPara()
                    if (qpara.isNotEmpty()) qpara.append('\n')
                    qpara.append(trimmed.removePrefix(">").trim())
                }
                trimmed.startsWith("# ") && blocks.isEmpty() && para.isEmpty() && !titleFromContent -> {
                    note.title = inlineToSpans(trimmed.removePrefix("# ").trim()).first
                    titleFromContent = true
                }
                trimmed.matches(Regex("#{1,3} .*")) -> {
                    flushPara()
                    val lvl = trimmed.takeWhile { it == '#' }.length
                    val (clean, spans) = inlineToSpans(trimmed.drop(lvl + 1).trim())
                    blocks.add(Block.Text(clean, heading = lvl, spans = spans))
                }
                trimmed.matches(Regex("[-*] \\[[ xX]].*")) -> {
                    flushPara()
                    val done = trimmed[3] == 'x' || trimmed[3] == 'X'
                    val itemText = inlineToSpans(trimmed.substring(5).trim()).first
                    val last = blocks.lastOrNull()
                    if (last is Block.Checklist && last.kind == Block.Checklist.KIND_CHECK) last.items.add(CheckItem(itemText, done))
                    else blocks.add(Block.Checklist(mutableListOf(CheckItem(itemText, done))))
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> {
                    flushPara()
                    val itemText = inlineToSpans(trimmed.substring(2).trim()).first
                    val last = blocks.lastOrNull()
                    if (last is Block.Checklist && last.kind == Block.Checklist.KIND_BULLET) last.items.add(CheckItem(itemText, false))
                    else blocks.add(Block.Checklist(mutableListOf(CheckItem(itemText, false)), Block.Checklist.KIND_BULLET))
                }
                trimmed.matches(Regex("\\d+\\. .*")) -> {
                    flushPara()
                    val itemText = inlineToSpans(trimmed.replaceFirst(Regex("^\\d+\\. "), "").trim()).first
                    val last = blocks.lastOrNull()
                    if (last is Block.Checklist && last.kind == Block.Checklist.KIND_NUMBER) last.items.add(CheckItem(itemText, false))
                    else blocks.add(Block.Checklist(mutableListOf(CheckItem(itemText, false)), Block.Checklist.KIND_NUMBER))
                }
                imgRegex.containsMatchIn(trimmed) -> {
                    flushPara()
                    val rel = imgRegex.find(trimmed)!!.groupValues[1]
                    importMedia(rel)?.let { blocks.add(Block.Image(it)) }
                }
                linkRegex.containsMatchIn(trimmed) && audioExts.any { trimmed.lowercase().endsWith(".$it)") } -> {
                    flushPara()
                    val rel = linkRegex.find(trimmed)!!.groupValues[1]
                    importMedia(rel)?.let { name -> blocks.add(Block.Audio(name, audioDurationMs(ctx, name))) }
                }
                trimmed.isEmpty() -> { flushPara() }
                else -> {
                    if (para.isNotEmpty()) para.append('\n')
                    para.append(line)
                }
            }
        }
        flushPara()
        flushQuote()
        if (blocks.isEmpty() && note.title.isBlank()) return note
        // consecutive plain paragraphs become one text block, like a typed note
        note.blocks = Note.mergePlainTextBlocks(blocks)
        return note
    }
}
