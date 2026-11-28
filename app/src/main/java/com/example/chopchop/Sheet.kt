package com.example.chopchop

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.min
import kotlin.math.roundToInt

object Sheet {

    fun build(sprites: List<Bitmap>, cell: Int, cols: Int): Pair<Bitmap, String> {
        val n = sprites.size
        val c = cols.coerceAtLeast(1)
        val used = min(c, n).coerceAtLeast(1)
        val rows = ((n + c - 1) / c).coerceAtLeast(1)
        val sw = used * cell
        val sh = rows * cell

        val sheet = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val dst = Rect()

        val json = StringBuilder()
        json.append("{\n")
        json.append("  \"sheetWidth\": ").append(sw).append(",\n")
        json.append("  \"sheetHeight\": ").append(sh).append(",\n")
        json.append("  \"cellSize\": ").append(cell).append(",\n")
        json.append("  \"columns\": ").append(used).append(",\n")
        json.append("  \"sprites\": [\n")

        for (i in 0 until n) {
            val s = sprites[i]
            val col = i % c
            val row = i / c
            val k = min(1f, min(cell.toFloat() / s.width, cell.toFloat() / s.height))
            val dw = (s.width * k).roundToInt().coerceAtLeast(1)
            val dh = (s.height * k).roundToInt().coerceAtLeast(1)
            val dx = col * cell + (cell - dw) / 2
            val dy = row * cell + (cell - dh) / 2
            dst.set(dx, dy, dx + dw, dy + dh)
            canvas.drawBitmap(s, null, dst, paint)

            json.append("    {\"name\": \"sprite_").append(i + 1)
            json.append("\", \"x\": ").append(dx)
            json.append(", \"y\": ").append(dy)
            json.append(", \"width\": ").append(dw)
            json.append(", \"height\": ").append(dh)
            json.append("}")
            if (i < n - 1) json.append(",")
            json.append("\n")
        }

        json.append("  ]\n")
        json.append("}\n")
        return Pair(sheet, json.toString())
    }
}