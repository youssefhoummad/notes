package com.temzit.notes

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat

/** First-run welcome: four short pages. Shown once on the first normal launch;
 *  Skip, the last button or leaving from page one records it. Replayable from Settings. */
class WelcomeActivity : BaseActivity() {
    override val contentMaxDp = 520

    private class Page(val icon: Int, val title: Int, val body: Int)

    private val pages = listOf(
        Page(R.drawable.ic_notes_tab, R.string.welcome_t1, R.string.welcome_b1),
        Page(R.drawable.ic_checklist, R.string.welcome_t2, R.string.welcome_b2),
        Page(R.drawable.ic_image, R.string.welcome_t3, R.string.welcome_b3),
        Page(R.drawable.ic_delete, R.string.welcome_t4, R.string.welcome_b4),
    )
    internal var index = 0
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_welcome)
        index = (savedInstanceState?.getInt("page", 0) ?: 0).coerceIn(0, pages.size - 1)

        findViewById<View>(R.id.welcomeSkip).setOnClickListener { done() }
        findViewById<View>(R.id.welcomeNext).setOnClickListener { next() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (index > 0) show(index - 1) else done() }
        })
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (Math.abs(vx) < 600 || Math.abs(vx) < Math.abs(vy)) return false
                val forward = if (Lang.isRtl(this@WelcomeActivity)) vx > 0 else vx < 0
                if (forward) next() else if (index > 0) show(index - 1)
                return true
            }
        })
        findViewById<View>(R.id.welcomePage).setOnTouchListener { v, ev ->
            val used = gd.onTouchEvent(ev)
            if (ev.action == MotionEvent.ACTION_UP && !used) v.performClick()
            true
        }
        show(index)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", index)
    }

    private fun done() { markSeen(this); finish() }

    private fun next() { if (index < pages.size - 1) show(index + 1) else done() }

    internal fun show(i: Int) {
        val moved = i != index
        val forward = i > index
        index = i
        if (moved) {
            val dir = if (Lang.isRtl(this)) -1 else 1
            val page = findViewById<View>(R.id.welcomePage)
            val shift = 32 * resources.displayMetrics.density * dir * (if (forward) 1 else -1)
            page.alpha = 0f; page.translationX = shift
            page.animate().alpha(1f).translationX(0f).setDuration(180).start()
        }
        val p = pages[i]
        val accent = Accent.current(this)
        val on = Accent.onAccent(this)
        val base = ContextCompat.getColor(this, R.color.window_bg)
        val bg = findViewById<View>(R.id.welcomeIconBg)
        bg.background = ContextCompat.getDrawable(this, R.drawable.welcome_tile)!!.mutate().also {
            it.setTint(androidx.core.graphics.ColorUtils.blendARGB(base, accent, 0.28f))
        }
        val icon = findViewById<ImageView>(R.id.welcomeIcon)
        icon.setImageResource(p.icon)
        icon.setColorFilter(androidx.core.graphics.ColorUtils.blendARGB(accent, 0xFF000000.toInt(), 0.55f))
        findViewById<TextView>(R.id.welcomeTitle).setText(p.title)
        findViewById<TextView>(R.id.welcomeBody).setText(p.body)
        val last = i == pages.size - 1
        findViewById<View>(R.id.welcomeSkip).visibility = if (last) View.INVISIBLE else View.VISIBLE
        val btn = findViewById<TextView>(R.id.welcomeNext)
        btn.setText(if (last) R.string.welcome_start else R.string.welcome_next)
        btn.setTextColor(on)
        btn.background = GradientDrawable().apply { cornerRadius = 28f * resources.displayMetrics.density; setColor(accent) }
        val dots = findViewById<LinearLayout>(R.id.welcomeDots)
        dots.removeAllViews()
        val d = resources.displayMetrics.density
        for (k in pages.indices) {
            val dot = View(this)
            val lp = LinearLayout.LayoutParams(((if (k == i) 24 else 10) * d).toInt(), (10 * d).toInt())
            lp.marginStart = (4 * d).toInt(); lp.marginEnd = (4 * d).toInt()
            dot.layoutParams = lp
            dot.background = GradientDrawable().apply {
                cornerRadius = 5 * d
                if (k == i) setColor(accent) else { setColor(0x00000000); setStroke((1.5f * d).toInt(), 0xFFB9BDC4.toInt()) }
            }
            dots.addView(dot)
        }
    }

    companion object {
        private const val KEY = "welcome_seen"
        fun seen(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(KEY, false)
        fun markSeen(ctx: Context) {
            ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean(KEY, true).commit()
        }
    }
}
