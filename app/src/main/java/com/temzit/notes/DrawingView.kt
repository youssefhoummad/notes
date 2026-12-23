package com.temzit.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

class DrawingView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    // the paint is created once per stroke, not on every frame of onDraw
    private data class Stroke(val path: Path, val color: Int, val width: Float) {
        val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = this@Stroke.color
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }

    private val strokes = mutableListOf<Stroke>()
    private var current: Stroke? = null
    var penColor: Int = Color.parseColor("#222222")
    var penWidth: Float = 8f

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.WHITE)
        for (s in strokes) canvas.drawPath(s.path, s.paint)
        current?.let { canvas.drawPath(it.path, it.paint) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // only the primary pointer draws: a second finger touching down must
        // not hijack or drop the stroke in progress
        val x = event.x; val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val p = Path().apply { moveTo(x, y) }
                current = Stroke(p, penColor, penWidth)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                current?.path?.lineTo(x, y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // a cancelled gesture (a system back-swipe or another view
                // taking over) keeps the ink that was already drawn: dropping
                // it lost the whole drawing, and isBlank() then discarded the
                // page on save
                current?.let { strokes.add(it) }
                current = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    fun undo() { if (strokes.isNotEmpty()) strokes.removeAt(strokes.size - 1); invalidate() }
    fun clearAll() { strokes.clear(); current = null; invalidate() }
    fun isBlank(): Boolean = strokes.isEmpty()

    fun render(): Bitmap {
        val w = if (width > 0) width else 1080
        val h = if (height > 0) height else 1080
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        draw(c)
        return bmp
    }
}
