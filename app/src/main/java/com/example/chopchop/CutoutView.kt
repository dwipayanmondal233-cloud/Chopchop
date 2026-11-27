package com.example.chopchop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

class CutoutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var bitmap: Bitmap? = null
    private var showChecker = false

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val darkPaint = Paint().apply { color = Color.parseColor("#2A2F3A") }
    private val lightPaint = Paint().apply { color = Color.parseColor("#4A5160") }
    private val dst = RectF()
    private val cell = 12f * resources.displayMetrics.density

    fun setImage(bmp: Bitmap?, checker: Boolean) {
        bitmap = bmp
        showChecker = checker
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return

        val scale = minOf(vw / bmp.width, vh / bmp.height)
        val w = bmp.width * scale
        val h = bmp.height * scale
        val left = (vw - w) / 2f
        val top = (vh - h) / 2f
        dst.set(left, top, left + w, top + h)

        if (showChecker) {
            canvas.save()
            canvas.clipRect(dst)
            canvas.drawRect(dst, darkPaint)
            var row = 0
            var y = top
            while (y < top + h) {
                var col = 0
                var x = left
                while (x < left + w) {
                    if ((row + col) % 2 == 0) {
                        canvas.drawRect(x, y, x + cell, y + cell, lightPaint)
                    }
                    x += cell
                    col++
                }
                y += cell
                row++
            }
            canvas.restore()
        }

        canvas.drawBitmap(bmp, null, dst, bitmapPaint)
    }
}