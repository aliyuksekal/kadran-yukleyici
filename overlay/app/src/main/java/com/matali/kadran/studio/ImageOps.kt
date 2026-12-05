package com.matali.kadran.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageOps {
    /** Resmi yeni renge boyar; gölgeler (parlaklık) ve saydamlık korunur. */
    fun tint(src: Bitmap, color: Int): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val tr = Color.red(color); val tg = Color.green(color); val tb = Color.blue(color)
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a == 0) continue
            val lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
            px[i] = Color.argb(a, (tr * lum).roundToInt(), (tg * lum).roundToInt(), (tb * lum).roundToInt())
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    fun scale(src: Bitmap, factor: Float): Bitmap {
        val w = max(1, (src.width * factor).roundToInt())
        val h = max(1, (src.height * factor).roundToInt())
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    fun typeface(i: Int): Typeface = when (i) {
        1 -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        2 -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        3 -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        4 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        else -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    /** 0-9 rakamlarını verilen kutuya (w×h) sığacak şekilde çizer. */
    fun digits(w: Int, h: Int, font: Int, color: Int): List<Bitmap> {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = typeface(font); this.color = color; textAlign = Paint.Align.CENTER }
        // yazı boyunu kutuya göre ayarla
        var size = h.toFloat()
        val r = Rect()
        repeat(12) {
            p.textSize = size
            var top = 0; var bottom = 0; var width = 0f
            for (d in 0..9) {
                p.getTextBounds(d.toString(), 0, 1, r)
                top = min(top, r.top); bottom = max(bottom, r.bottom)
                width = max(width, p.measureText(d.toString()))
            }
            val k = min((h - 2f) / (bottom - top).coerceAtLeast(1), (w - 2f) / width.coerceAtLeast(1f))
            if (k in 0.97f..1.01f) return@repeat
            size *= k
        }
        p.textSize = size
        var top = 0; var bottom = 0
        for (d in 0..9) { p.getTextBounds(d.toString(), 0, 1, r); top = min(top, r.top); bottom = max(bottom, r.bottom) }
        val baseline = (h - (bottom - top)) / 2f - top
        return (0..9).map { d ->
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).drawText(d.toString(), w / 2f, baseline, p)
            b
        }
    }
}
