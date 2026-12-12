package com.temzit.notes

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NotesAdapter(
    private val onOpen: (Note) -> Unit,
    private val onSelectionChange: (Int) -> Unit
) : RecyclerView.Adapter<NotesAdapter.VH>() {

    private val items = mutableListOf<Note>()
    private val scope = CoroutineScope(Dispatchers.Main)
    private val selected = mutableSetOf<Long>()

    var selecting = false
        private set

    /** List mode: one note per row (item_note_row) instead of the card grid. */
    var listMode: Boolean = false

    fun submit(list: List<Note>) {
        items.clear(); items.addAll(list)
        if (selecting) {
            val ids = items.map { it.id }.toSet()
            selected.retainAll(ids)
            if (selected.isEmpty()) selecting = false
            onSelectionChange(selected.size)
        }
        notifyDataSetChanged()
    }

    fun selectedNotes(): List<Note> = items.filter { selected.contains(it.id) }

    fun clearSelection() {
        if (!selecting && selected.isEmpty()) return
        val was = selected.toList()
        selecting = false
        selected.clear()
        was.forEach { notifyCardSelection(it) }
        onSelectionChange(0)
    }

    private fun toggle(n: Note) {
        if (!selected.add(n.id)) selected.remove(n.id)
        if (selected.isEmpty()) selecting = false
        notifyCardSelection(n.id)
        onSelectionChange(selected.size)
    }

    /** Only the outline of that one card changes; nothing is rebound, so no image is
     *  reloaded and no card changes height (a full rebind made the grid jump). */
    private fun notifyCardSelection(id: Long) {
        val i = items.indexOfFirst { it.id == id }
        if (i >= 0) notifyItemChanged(i, PAYLOAD_SELECTION)
    }

    override fun onAttachedToRecyclerView(rv: RecyclerView) {
        super.onAttachedToRecyclerView(rv)
        // no cross-fade when a card's outline changes
        (rv.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    private fun applySelection(h: VH, n: Note) {
        val card = h.itemView as MaterialCardView
        if (selecting && selected.contains(n.id)) {
            card.strokeColor = Accent.current(h.itemView.context)
            card.strokeWidth = (2f * h.itemView.resources.displayMetrics.density).toInt()
        } else {
            card.strokeWidth = 0
        }
    }

    companion object { private const val PAYLOAD_SELECTION = "selection" }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val image: ImageView = v.findViewById(R.id.cardImage)
        val pin: ImageView = v.findViewById(R.id.cardPin)
        val title: TextView = v.findViewById(R.id.cardTitle)
        val preview: TextView = v.findViewById(R.id.cardPreview)
        val date: TextView = v.findViewById(R.id.cardDate)
    }

    override fun getItemViewType(position: Int): Int = if (listMode) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val layout = if (viewType == 1) R.layout.item_note_row else R.layout.item_note_card
        val h = VH(LayoutInflater.from(parent.context).inflate(layout, parent, false))
        // his request: images show with rounded corners
        h.image.clipToOutline = true
        h.image.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                val r = 12f * view.resources.displayMetrics.density
                outline.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
        return h
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == PAYLOAD_SELECTION }) {
            applySelection(h, items[position])
            return
        }
        super.onBindViewHolder(h, position, payloads)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val n = items[position]
        h.title.visibility = if (n.title.isBlank()) View.GONE else View.VISIBLE
        h.title.text = n.title
        h.title.textSize = FontScale.cardTitle(h.itemView.context)
        h.preview.textSize = FontScale.cardPreview(h.itemView.context)
        FontScale.typeface(h.itemView.context)?.let { tf ->
            h.title.typeface = tf
            h.preview.typeface = tf
        } ?: run {
            h.title.typeface = android.graphics.Typeface.DEFAULT
            h.preview.typeface = android.graphics.Typeface.DEFAULT
        }
        val p = n.preview()
        val raw = if (p.isBlank()) h.itemView.context.getString(R.string.no_text) else p
        // checkbox glyphs are icon-like: always render them in the system font,
        // never in the user's custom font
        val sp = android.text.SpannableString(raw)
        for (i in raw.indices) {
            if (raw[i] == '☐' || raw[i] == '☑' || raw[i] == '•') {
                sp.setSpan(android.text.style.TypefaceSpan("sans-serif"), i, i + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        h.preview.text = sp
        FontScale.applyWeight(h.preview)
        h.date.text = Fmt.card(h.itemView.context, n.updated)
        // a pinned note carries a small pin in its footer
        h.pin.visibility = if (n.pinned) View.VISIBLE else View.GONE
        h.pin.imageTintList = android.content.res.ColorStateList.valueOf(Accent.current(h.itemView.context))

        // selection state = a thin yellow outline around the card
        val card = h.itemView as MaterialCardView
        // a themed note keeps its color on its card (frame stays editor-only)
        card.setCardBackgroundColor(ThemeColors.bgColor(h.itemView.context, n.theme,
            ContextCompat.getColor(h.itemView.context, R.color.card_bg)))
        // themed cards take the theme's text colors (default = app colors)
        h.title.setTextColor(ThemeColors.textPrimary(h.itemView.context, n.theme))
        h.preview.setTextColor(ThemeColors.textSecondary(h.itemView.context, n.theme))
        h.date.setTextColor(ThemeColors.textFaint(h.itemView.context, n.theme))
        applySelection(h, n)

        val img = n.firstImage()
        if (img != null) {
            h.image.visibility = View.VISIBLE
            h.image.tag = img
            h.image.setImageDrawable(null)
            val w = h.image.resources.displayMetrics.widthPixels / 2
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { MediaFiles.thumb(h.image.context, img, w) }
                if (h.image.tag == img && bmp != null) h.image.setImageBitmap(bmp)
            }
        } else {
            h.image.visibility = View.GONE
            h.image.setImageDrawable(null)
            h.image.tag = null
        }

        h.itemView.setOnClickListener { if (selecting) toggle(n) else onOpen(n) }
        h.itemView.setOnLongClickListener {
            if (!selecting) {
                selecting = true
                selected.add(n.id)
                notifyCardSelection(n.id)
                onSelectionChange(selected.size)
            }
            true
        }
    }
}
