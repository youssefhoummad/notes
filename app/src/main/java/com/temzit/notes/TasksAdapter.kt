package com.temzit.notes

import android.annotation.SuppressLint
import android.graphics.Paint
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import kotlin.math.abs

class TasksAdapter(
    private val onToggleItem: (Note) -> Unit,
    private val onOpen: (Note) -> Unit,
    private val onDelete: (Note) -> Unit
) : RecyclerView.Adapter<TasksAdapter.VH>() {

    private val items = mutableListOf<Note>()
    private val expanded = mutableMapOf<Long, Boolean>()
    private var revealedId: Long = -1

    fun submit(list: List<Note>) {
        items.clear(); items.addAll(list)
        revealedId = -1
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val card: MaterialCardView = v.findViewById(R.id.taskCard)
        val title: TextView = v.findViewById(R.id.taskTitle)
        val progress: TextView = v.findViewById(R.id.taskProgress)
        val chevron: ImageView = v.findViewById(R.id.taskChevron)
        val itemsBox: LinearLayout = v.findViewById(R.id.taskItems)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_task_card, parent, false))

    override fun getItemCount(): Int = items.size

    private fun revealW(v: View): Int = (96 * v.resources.displayMetrics.density).toInt()

    private fun setRevealed(h: VH, note: Note, revealed: Boolean) {
        val old = revealedId
        revealedId = if (revealed) note.id else -1
        if (old != -1L && old != revealedId) {
            val oi = items.indexOfFirst { it.id == old }
            if (oi >= 0) notifyItemChanged(oi)
        }
        h.card.animate().translationX(if (revealed) revealW(h.itemView).toFloat() else 0f).setDuration(150).start()
    }

    fun closeReveal() {
        if (revealedId != -1L) {
            val i = items.indexOfFirst { it.id == revealedId }
            revealedId = -1
            if (i >= 0) notifyItemChanged(i)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onBindViewHolder(h: VH, position: Int) {
        val n = items[position]
        val allItems = n.checklistItems().filter { it.text.isNotBlank() }
        val done = allItems.count { it.done }
        val total = allItems.size
        val complete = n.isComplete()

        h.title.text = n.title.ifBlank { h.itemView.context.getString(R.string.tab_tasks) }
        h.title.textSize = FontScale.cardTitle(h.itemView.context)
        h.title.setTypeface(FontScale.typeface(h.itemView.context) ?: Typeface.DEFAULT, Typeface.BOLD)
        // a fully-checked task is grayed out (its items already are, via styleItem)
        h.title.setTextColor(if (complete) ThemeColors.textFaint(h.itemView.context, n.theme)
            else ThemeColors.textPrimary(h.itemView.context, n.theme))
        h.progress.text = "$done/$total"
        h.progress.setTextColor(if (complete) ThemeColors.textFaint(h.itemView.context, n.theme)
            else ThemeColors.textSecondary(h.itemView.context, n.theme))

        val isOpen = expanded[n.id] ?: true
        h.chevron.setImageResource(if (isOpen) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
        h.chevron.setOnClickListener {
            expanded[n.id] = !isOpen
            notifyItemChanged(position)
        }

        h.itemsBox.removeAllViews()
        h.itemsBox.visibility = if (isOpen) View.VISIBLE else View.GONE
        if (isOpen) {
            val inf = LayoutInflater.from(h.itemView.context)
            for (item in allItems) {
                val row = inf.inflate(R.layout.item_task_subitem, h.itemsBox, false)
                val cb = row.findViewById<CheckBox>(R.id.subCheck)
                // check mark follows the chosen accent
                cb.buttonTintList = Accent.checkboxTint(h.itemView.context)
                val tv = row.findViewById<TextView>(R.id.subText)
                tv.textSize = FontScale.body(h.itemView.context)
                tv.typeface = FontScale.typeface(h.itemView.context) ?: Typeface.DEFAULT
                FontScale.applyWeight(tv)
                tv.text = item.text
                styleItem(tv, item.done, n.theme)
                cb.setOnCheckedChangeListener(null)
                cb.isChecked = item.done
                cb.setOnCheckedChangeListener { _, checked ->
                    item.done = checked
                    styleItem(tv, checked, n.theme)
                    onToggleItem(n)
                    val d = allItems.count { it.done }
                    h.progress.text = "$d/${allItems.size}"
                    val nowComplete = allItems.isNotEmpty() && d == allItems.size
                    h.title.setTextColor(if (nowComplete) ThemeColors.textFaint(h.itemView.context, n.theme)
                        else ThemeColors.textPrimary(h.itemView.context, n.theme))
                    h.progress.setTextColor(if (nowComplete) ThemeColors.textFaint(h.itemView.context, n.theme)
                        else ThemeColors.textSecondary(h.itemView.context, n.theme))
                }
                h.itemsBox.addView(row)
            }
        }

        h.title.setOnClickListener {
            if (revealedId == n.id) setRevealed(h, n, false) else onOpen(n)
        }

        // a themed task keeps its color on its card too
        h.card.setCardBackgroundColor(ThemeColors.bgColor(h.itemView.context, n.theme,
            ContextCompat.getColor(h.itemView.context, R.color.card_bg)))
        h.card.translationX = if (revealedId == n.id) revealW(h.itemView).toFloat() else 0f
    }

    // Swipe left-to-right on a task card reveals the red delete strip.
    // Lives at the RecyclerView level: the card's clickable children (title,
    // checkboxes, chevron) consume touches, so an item-level touch listener
    // never sees the gesture on a real device.
    fun attachTo(rv: RecyclerView) {
        val slop = ViewConfiguration.get(rv.context).scaledTouchSlop
        rv.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            private var downX = 0f
            private var downY = 0f
            private var dragging = false
            private var vh: VH? = null
            private var note: Note? = null

            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.x; downY = e.y
                        dragging = false
                        val child = rv.findChildViewUnder(e.x, e.y)
                        vh = child?.let { rv.getChildViewHolder(it) as? VH }
                        note = vh?.bindingAdapterPosition?.takeIf { it >= 0 }?.let { items.getOrNull(it) }
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (dragging) return true
                        val dx = e.x - downX
                        val dy = e.y - downY
                        if (vh != null && abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                            dragging = true
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (dragging) return true
                        val h = vh; val n = note
                        if (h != null && n != null && revealedId == n.id) {
                            // tap on the exposed red strip deletes, tap on the card closes
                            if (e.x < h.itemView.left + h.card.translationX) onDelete(n)
                            else setRevealed(h, n, false)
                            vh = null; note = null
                            return true
                        }
                    }
                }
                return false
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                val h = vh ?: return
                val n = note ?: return
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        val base = if (revealedId == n.id) revealW(h.itemView).toFloat() else 0f
                        h.card.translationX = (base + (e.x - downX)).coerceIn(0f, revealW(h.itemView).toFloat())
                    }
                    MotionEvent.ACTION_UP -> {
                        setRevealed(h, n, h.card.translationX > revealW(h.itemView) / 2f)
                        dragging = false; vh = null; note = null
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        setRevealed(h, n, revealedId == n.id)
                        dragging = false
                    }
                }
            }
        })
    }

    private fun styleItem(tv: TextView, done: Boolean, theme: Int) {
        if (done) {
            tv.paintFlags = tv.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            tv.setTextColor(ThemeColors.textFaint(tv.context, theme))
        } else {
            tv.paintFlags = tv.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            tv.setTextColor(ThemeColors.textPrimary(tv.context, theme))
        }
    }
}
