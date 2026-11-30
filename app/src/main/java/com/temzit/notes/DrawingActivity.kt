package com.temzit.notes

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.ImageButton
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import java.io.FileOutputStream

class DrawingActivity : AppCompatActivity() {

    private lateinit var view: DrawingView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_drawing)
        view = findViewById(R.id.drawingView)

        findViewById<ImageButton>(R.id.btnBackDraw).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.btnUndoDraw).setOnClickListener { view.undo() }
        findViewById<ImageButton>(R.id.btnClearDraw).setOnClickListener { view.clearAll() }
        findViewById<ImageButton>(R.id.btnSaveDraw).setOnClickListener { save() }

        findViewById<ImageView>(R.id.colorBlack).setOnClickListener { view.penColor = Color.parseColor("#222222") }
        findViewById<ImageView>(R.id.colorRed).setOnClickListener { view.penColor = Color.parseColor("#E53935") }
        findViewById<ImageView>(R.id.colorBlue).setOnClickListener { view.penColor = Color.parseColor("#1E88E5") }
    }

    /** Crop the rendered canvas to the bounding box of the strokes, with padding. */
    private fun cropToContent(bmp: android.graphics.Bitmap, pad: Int): android.graphics.Bitmap {
        val w = bmp.width
        val h = bmp.height
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        val row = IntArray(w)
        for (y in 0 until h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val p = row[x]
                if ((p shr 16 and 0xFF) < 245 || (p shr 8 and 0xFF) < 245 || (p and 0xFF) < 245) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return bmp
        val x0 = (minX - pad).coerceAtLeast(0)
        val y0 = (minY - pad).coerceAtLeast(0)
        val x1 = (maxX + pad).coerceAtMost(w - 1)
        val y1 = (maxY + pad).coerceAtMost(h - 1)
        return android.graphics.Bitmap.createBitmap(bmp, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
    }

    private fun save() {
        if (view.isBlank()) { finish(); return }
        val name = MediaFiles.newName("png")
        val f = MediaFiles.file(this, name)
        try {
            FileOutputStream(f).use { cropToContent(view.render(), 48).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            setResult(RESULT_OK, Intent().putExtra("path", name))
        } catch (_: Exception) {}
        finish()
    }
}
