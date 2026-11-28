package com.example.chopchop

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

object Fx {

    fun apply(src: Bitmap, line: Int, color: Int, shadow: Int): Bitmap {
        if (line <= 0 && shadow == 0) return src

        val longest = max(src.width, src.height)
        val d = if (shadow > 0) max(2, longest / 32) else 0
        val blur = if (shadow == 2) max(2, d) else 0
        val pad = line + d + blur + 1
        val w = src.width + 2 * pad
        val h = src.height + 2 * pad

        val shape = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val sc = Canvas(shape)

        if (line > 0) {
            val tint = Paint(Paint.FILTER_BITMAP_FLAG)
            tint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            val radii = listOf(line, (line + 1) / 2).distinct()
            for (r in radii) {
                val n = max(16, r * 8)
                for (i in 0 until n) {
                    val ang = 2.0 * PI * i / n
                    val ox = pad + (cos(ang) * r).roundToInt()
                    val oy = pad + (sin(ang) * r).roundToInt()
                    sc.drawBitmap(src, ox.toFloat(), oy.toFloat(), tint)
                }
            }
        }
        sc.drawBitmap(src, pad.toFloat(), pad.toFloat(), null)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)

        if (shadow > 0) {
            val sh = makeShadow(shape, blur)
            oc.drawBitmap(sh, d.toFloat(), d.toFloat(), null)
            sh.recycle()
        }
        oc.drawBitmap(shape, 0f, 0f, null)
        shape.recycle()
        return out
    }

    private fun makeShadow(shape: Bitmap, blur: Int): Bitmap {
        val w = shape.width
        val h = shape.height
        val px = IntArray(w * h)
        shape.getPixels(px, 0, w, 0, 0, w, h)
        var a = IntArray(w * h)
        for (i in px.indices) {
            a[i] = (px[i] ushr 24) * 140 / 255
        }
        if (blur > 0) {
            val tmp = IntArray(w * h)
            boxBlur(a, tmp, w, h, blur, true)
            boxBlur(tmp, a, w, h, blur, false)
        }
        for (i in px.indices) {
            px[i] = a[i] shl 24
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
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
}