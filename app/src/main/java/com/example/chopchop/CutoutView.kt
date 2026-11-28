package com.example.chopchop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

class CutoutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Mode { ERASE, RESTORE }

    private class Snap(val bmp: Bitmap, val ox: Int, val oy: Int)

    companion object {
        private const val MAX_UNDO = 5
    }

    var mode = Mode.ERASE
    var brushDp = 30f
    var onUndoChanged: ((Boolean) -> Unit)? = null

    private var plain: Bitmap? = null
    private var work: Bitmap? = null
    private var source: Bitmap? = null
    private var display: Bitmap? = null
    private var offX = 0
    private var offY = 0
    private var softRadius = 0
    private var softVersion = 0
    private var stroking = false
    private val undoStack = ArrayDeque<Snap>()

    private var editCanvas: Canvas? = null
    private var linePaint: Paint? = null
    private var dotPaint: Paint? = null
    private var lastX = 0f
    private var lastY = 0f
    private var cursorX = -1f
    private var cursorY = -1f
    private var scale = 1f

    private val density = resources.displayMetrics.density
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val darkPaint = Paint().apply { color = Color.parseColor("#2A2F3A") }
    private val lightPaint = Paint().apply { color = Color.parseColor("#4A5160") }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.parseColor("#00E5FF")
    }
    private val dst = RectF()
    private val cell = 12f * density

    fun setPlain(bmp: Bitmap?) {
        clearStack()
        softVersion++
        stroking = false
        work?.recycle()
        work = null
        display?.recycle()
        display = null
        source = null
        plain = bmp
        invalidate()
    }

    fun setCutout(fg: Bitmap, src: Bitmap) {
        val copy = fg.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw IllegalStateException("Not enough memory")
        val s = if (src.width == copy.width && src.height == copy.height) {
            src
        } else {
            Bitmap.createScaledBitmap(src, copy.width, copy.height, true)
        }
        clearStack()
        softVersion++
        stroking = false
        work?.recycle()
        display?.recycle()
        display = null
        work = copy
        source = s
        offX = 0
        offY = 0
        softRadius = 0
        invalidate()
    }

    fun setSoftness(radius: Int) {
        softRadius = radius.coerceIn(0, 8)
        recomputeSoft()
    }

    fun undo(): Boolean {
        if (stroking || undoStack.isEmpty()) return false
        val snap = undoStack.removeLast()
        work?.recycle()
        work = snap.bmp
        offX = snap.ox
        offY = snap.oy
        display?.recycle()
        display = null
        recomputeSoft()
        notifyUndo()
        invalidate()
        return true
    }

    fun getResult(): Bitmap? {
        val w = work ?: return null
        val c = w.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        if (softRadius > 0) {
            softenEdges(c, softRadius)
        }
        return c
    }

    fun autoCrop(): Boolean {
        val w = work ?: return false
        if (stroking) return false
        val width = w.width
        val height = w.height
        val px = IntArray(width * height)
        w.getPixels(px, 0, width, 0, 0, width, height)
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if ((px[row + x] ushr 24) > 8) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return false
        val pad = 2
        val l = (minX - pad).coerceAtLeast(0)
        val t = (minY - pad).coerceAtLeast(0)
        val r = (maxX + pad).coerceAtMost(width - 1)
        val b = (maxY + pad).coerceAtMost(height - 1)
        val rw = r - l + 1
        val rh = b - t + 1
        if (rw >= width && rh >= height) return false

        pushUndo()
        var cropped = Bitmap.createBitmap(w, l, t, rw, rh)
        if (!cropped.isMutable) {
            val m = cropped.copy(Bitmap.Config.ARGB_8888, true)
            cropped.recycle()
            cropped = m
        }
        work = cropped
        w.recycle()
        offX += l
        offY += t
        display?.recycle()
        display = null
        recomputeSoft()
        invalidate()
        return true
    }

    private fun clearStack() {
        while (undoStack.isNotEmpty()) {
            undoStack.removeLast().bmp.recycle()
        }
        notifyUndo()
    }

    private fun notifyUndo() {
        onUndoChanged?.invoke(undoStack.isNotEmpty())
    }

    private fun pushUndo() {
        val w = work ?: return
        val copy = try {
            w.copy(Bitmap.Config.ARGB_8888, true)
        } catch (t: Throwable) {
            null
        } ?: return
        undoStack.addLast(Snap(copy, offX, offY))
        while (undoStack.size > MAX_UNDO) {
            undoStack.removeFirst().bmp.recycle()
        }
        notifyUndo()
    }

    private fun recomputeSoft() {
        softVersion++
        val ver = softVersion
        val w = work
        if (w == null || softRadius <= 0) {
            display?.recycle()
            display = null
            invalidate()
            return
        }
        val copy = try {
            w.copy(Bitmap.Config.ARGB_8888, true)
        } catch (t: Throwable) {
            null
        } ?: return
        val radius = softRadius
        Thread {
            try {
                softenEdges(copy, radius)
            } catch (t: Throwable) {
            }
            post {
                if (ver == softVersion && !stroking && work != null) {
                    val old = display
                    display = copy
                    old?.recycle()
                    invalidate()
                } else {
                    copy.recycle()
                }
            }
        }.start()
    }

    private fun softenEdges(bmp: Bitmap, r: Int) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val a = IntArray(w * h)
        for (i in px.indices) a[i] = px[i] ushr 24
        val tmp = IntArray(w * h)
        boxBlur(a, tmp, w, h, r, true)
        boxBlur(tmp, a, w, h, r, false)
        for (i in px.indices) {
            val old = px[i] ushr 24
            val na = if (a[i] < old) a[i] else old
            px[i] = (na shl 24) or (px[i] and 0x00FFFFFF)
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun clampInt(v: Int, lo: Int, hi: Int): Int {
        return if (v < lo) lo else if (v > hi) hi else v
    }

    private fun boxBlur(src: IntArray, out: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val size = 2 * r + 1
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val step = if (horizontal) 1 else w
        for (l in 0 until lines) {
            val base = if (horizontal) l * w else l
            var sum = 0
            for (i in -r..r) {
                sum += src[base + clampInt(i, 0, len - 1) * step]
            }
            for (i in 0 until len) {
                out[base + i * step] = sum / size
                val add = clampInt(i + r + 1, 0, len - 1)
                val rem = clampInt(i - r, 0, len - 1)
                sum += src[base + add * step] - src[base + rem * step]
            }
        }
    }

    private fun layoutRect(b: Bitmap): Boolean {
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return false
        scale = minOf(vw / b.width, vh / b.height)
        val w = b.width * scale
        val h = b.height * scale
        val left = (vw - w) / 2f
        val top = (vh - h) / 2f
        dst.set(left, top, left + w, top + h)
        return true
    }

    private fun makePaint(src: Bitmap, widthPx: Float, fill: Boolean): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = widthPx
        if (mode == Mode.ERASE) {
            p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        } else {
            val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val m = Matrix()
            m.setTranslate(-offX.toFloat(), -offY.toFloat())
            shader.setLocalMatrix(m)
            p.shader = shader
        }
        return p
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val w = work ?: return false
        val s = source ?: return false
        if (!layoutRect(w)) return false
        val bx = (e.x - dst.left) / scale
        val by = (e.y - dst.top) / scale

        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                pushUndo()
                stroking = true
                softVersion++
                display?.recycle()
                display = null
                val widthPx = brushDp * density / scale
                linePaint = makePaint(s, widthPx, false)
                dotPaint = makePaint(s, widthPx, true)
                val c = Canvas(w)
                editCanvas = c
                c.drawCircle(bx, by, widthPx / 2f, dotPaint!!)
                lastX = bx
                lastY = by
                cursorX = e.x
                cursorY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (stroking) {
                    editCanvas?.drawLine(lastX, lastY, bx, by, linePaint!!)
                    lastX = bx
                    lastY = by
                    cursorX = e.x
                    cursorY = e.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (stroking) {
                    stroking = false
                    editCanvas = null
                    cursorX = -1f
                    cursorY = -1f
                    recomputeSoft()
                }
            }
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = work
        val base = w ?: plain ?: return
        if (!layoutRect(base)) return

        if (w != null) drawChecker(canvas)

        val shown: Bitmap = if (w != null) {
            if (stroking) w else (display ?: w)
        } else {
            base
        }
        canvas.drawBitmap(shown, null, dst, bitmapPaint)

        if (cursorX >= 0f) {
            canvas.drawCircle(cursorX, cursorY, brushDp * density / 2f, cursorPaint)
        }
    }

    private fun drawChecker(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(dst)
        canvas.drawRect(dst, darkPaint)
        var row = 0
        var y = dst.top
        while (y < dst.bottom) {
            var col = 0
            var x = dst.left
            while (x < dst.right) {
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
}