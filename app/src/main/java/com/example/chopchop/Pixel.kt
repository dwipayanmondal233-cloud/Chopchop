package com.example.chopchop

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object Pixel {

    val blockOptions = intArrayOf(0, 1, 2, 3, 4, 6, 8, 12)
    val colorOptions = intArrayOf(2, 4, 8, 16, 32, 64)

    var block = 0
    var colors = 16

    fun apply(src: Bitmap, block: Int, colors: Int): Bitmap {
        if (block <= 0) return src
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        val sw = (w + block - 1) / block
        val sh = (h + block - 1) / block
        val small = IntArray(sw * sh)

        for (by in 0 until sh) {
            val y0 = by * block
            val y1 = minOf(h, y0 + block)
            for (bx in 0 until sw) {
                val x0 = bx * block
                val x1 = minOf(w, x0 + block)
                var n = 0L
                var aSum = 0L
                var r = 0L
                var g = 0L
                var b = 0L
                for (y in y0 until y1) {
                    val row = y * w
                    for (x in x0 until x1) {
                        val p = px[row + x]
                        val a = (p ushr 24).toLong()
                        n++
                        aSum += a
                        if (a > 0L) {
                            r += ((p shr 16) and 255) * a
                            g += ((p shr 8) and 255) * a
                            b += (p and 255) * a
                        }
                    }
                }
                if (n > 0L && aSum > 0L && aSum >= 128L * n) {
                    val rr = (r / aSum).toInt()
                    val gg = (g / aSum).toInt()
                    val bb = (b / aSum).toInt()
                    small[by * sw + bx] = (255 shl 24) or (rr shl 16) or (gg shl 8) or bb
                } else {
                    small[by * sw + bx] = 0
                }
            }
        }

        quantize(small, colors)

        val out = IntArray(w * h)
        for (y in 0 until h) {
            val srow = (y / block) * sw
            val orow = y * w
            for (x in 0 until w) {
                out[orow + x] = small[srow + x / block]
            }
        }
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        return result
    }

    private fun quantize(small: IntArray, maxColors: Int) {
        var count = 0
        for (v in small) if ((v ushr 24) != 0) count++
        if (count == 0) return
        val all = IntArray(count)
        var k = 0
        for (i in small.indices) {
            if ((small[i] ushr 24) != 0) {
                all[k] = i
                k++
            }
        }

        val boxes = ArrayList<IntArray>()
        boxes.add(all)

        while (boxes.size < maxColors) {
            var bi = -1
            var bestRange = 0
            var bestShift = 16
            for (bIdx in boxes.indices) {
                val bx = boxes[bIdx]
                if (bx.size < 2) continue
                for (ch in 0..2) {
                    val shift = 16 - 8 * ch
                    var lo = 255
                    var hi = 0
                    for (id in bx) {
                        val v = (small[id] shr shift) and 255
                        if (v < lo) lo = v
                        if (v > hi) hi = v
                    }
                    val range = hi - lo
                    if (range > bestRange) {
                        bestRange = range
                        bi = bIdx
                        bestShift = shift
                    }
                }
            }
            if (bi < 0) break

            val bx = boxes.removeAt(bi)
            val keys = LongArray(bx.size)
            for (j in bx.indices) {
                val v = (small[bx[j]] shr bestShift) and 255
                keys[j] = (v.toLong() shl 32) or bx[j].toLong()
            }
            keys.sort()
            val mid = keys.size / 2
            val first = IntArray(mid)
            val second = IntArray(keys.size - mid)
            for (j in 0 until mid) {
                first[j] = (keys[j] and 0xFFFFFFFFL).toInt()
            }
            for (j in mid until keys.size) {
                second[j - mid] = (keys[j] and 0xFFFFFFFFL).toInt()
            }
            boxes.add(first)
            boxes.add(second)
        }

        for (bx in boxes) {
            if (bx.isEmpty()) continue
            var r = 0L
            var g = 0L
            var b = 0L
            for (id in bx) {
                val v = small[id]
                r += (v shr 16) and 255
                g += (v shr 8) and 255
                b += v and 255
            }
            val n = bx.size.toLong()
            val color = (255 shl 24) or
                ((r / n).toInt() shl 16) or
                ((g / n).toInt() shl 8) or
                (b / n).toInt()
            for (id in bx) small[id] = color
        }
    }

    fun showDialog(activity: Activity, onChange: (String) -> Unit) {
        val d = activity.resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val box = LinearLayout(activity)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad, pad, pad)

        val info = TextView(activity)
        info.textSize = 14f
        val sizeBtn = Button(activity)
        val colorBtn = Button(activity)
        val offBtn = Button(activity)

        fun refresh() {
            info.text = "Pixel size is measured at export size.\nTap SEE to check the look."
            sizeBtn.text = "PIXEL SIZE " + (if (block == 0) "OFF" else block.toString())
            colorBtn.text = "COLORS $colors"
            offBtn.text = "TURN FILTER OFF"
        }

        sizeBtn.setOnClickListener {
            var i = blockOptions.indexOf(block)
            if (i < 0) i = 0
            block = blockOptions[(i + 1) % blockOptions.size]
            refresh()
            onChange(
                if (block == 0) "Pixel filter off." else "Pixel size $block, $colors colors."
            )
        }
        colorBtn.setOnClickListener {
            var i = colorOptions.indexOf(colors)
            if (i < 0) i = 3
            colors = colorOptions[(i + 1) % colorOptions.size]
            refresh()
            onChange(
                if (block == 0) "Colors set to $colors. Pixel size is still OFF."
                else "Pixel size $block, $colors colors."
            )
        }
        offBtn.setOnClickListener {
            block = 0
            refresh()
            onChange("Pixel filter off.")
        }

        box.addView(info)
        box.addView(sizeBtn)
        box.addView(colorBtn)
        box.addView(offBtn)
        refresh()

        AlertDialog.Builder(activity)
            .setTitle("Pixel-art filter")
            .setView(box)
            .setPositiveButton("CLOSE", null)
            .show()
    }
}