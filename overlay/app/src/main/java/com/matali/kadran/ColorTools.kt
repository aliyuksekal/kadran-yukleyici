package com.matali.kadran

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Arka plana göre okunur renk seçmek için yardımcılar. */
object ColorTools {
    /** WCAG göreli parlaklık (0 = siyah, 1 = beyaz). */
    fun luminance(c: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
    }

    fun contrast(a: Double, b: Double): Double = (max(a, b) + 0.05) / (min(a, b) + 0.05)

    /** Bir bölgenin ortalama rengi (saydam pikseller atlanır). Bölge yoksa tüm resim. */
    fun average(b: Bitmap, region: RectF? = null): Int? {
        val l = (region?.left?.toInt() ?: 0).coerceIn(0, b.width - 1)
        val t = (region?.top?.toInt() ?: 0).coerceIn(0, b.height - 1)
        val r = (region?.right?.toInt() ?: b.width).coerceIn(l + 1, b.width)
        val bt = (region?.bottom?.toInt() ?: b.height).coerceIn(t + 1, b.height)
        val step = max(1, max(r - l, bt - t) / 48)
        var sr = 0L; var sg = 0L; var sb = 0L; var n = 0L
        var y = t
        while (y < bt) {
            var x = l
            while (x < r) {
                val c = b.getPixel(x, y)
                val a = c ushr 24
                if (a > 32) { sr += Color.red(c) * a; sg += Color.green(c) * a; sb += Color.blue(c) * a; n += a }
                x += step
            }
            y += step
        }
        if (n == 0L) return null
        return Color.rgb((sr / n).toInt(), (sg / n).toInt(), (sb / n).toInt())
    }

    /** Resimdeki en canlı (doygun) renk; vurgu rengi için. */
    fun vivid(b: Bitmap): Int? {
        val step = max(1, max(b.width, b.height) / 64)
        val hsv = FloatArray(3)
        val bins = HashMap<Int, IntArray>() // ton dilimi -> [adet, r, g, b]
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val c = b.getPixel(x, y)
                if (c ushr 24 > 200) {
                    Color.colorToHSV(c, hsv)
                    if (hsv[1] > 0.35f && hsv[2] > 0.3f) {
                        val bin = (hsv[0] / 20f).toInt()
                        val v = bins.getOrPut(bin) { IntArray(4) }
                        v[0]++; v[1] += Color.red(c); v[2] += Color.green(c); v[3] += Color.blue(c)
                    }
                }
                x += step
            }
            y += step
        }
        val best = bins.values.maxByOrNull { it[0] } ?: return null
        if (best[0] < 6) return null
        val c = Color.rgb(best[1] / best[0], best[2] / best[0], best[3] / best[0])
        Color.colorToHSV(c, hsv)
        hsv[1] = max(hsv[1], 0.6f); hsv[2] = max(hsv[2], 0.85f)
        return Color.HSVToColor(hsv)
    }

    /**
     * [want] rengini [background] üstünde okunur yapar: gerekirse açar ya da koyulaştırır;
     * olmazsa beyaz/siyah verir.
     */
    fun readableOn(background: Int, want: Int, minContrast: Double = 3.0): Int {
        val lb = luminance(background)
        if (contrast(luminance(want), lb) >= minContrast) return want
        val hsv = FloatArray(3)
        Color.colorToHSV(want, hsv)
        val darkBg = lb < 0.35
        for (i in 1..10) {
            if (darkBg) { hsv[2] = min(1f, hsv[2] + 0.1f); hsv[1] = max(0f, hsv[1] - 0.06f) } else hsv[2] = max(0f, hsv[2] - 0.1f)
            val c = Color.HSVToColor(hsv)
            if (contrast(luminance(c), lb) >= minContrast) return c
        }
        return if (darkBg) Color.WHITE else 0xFF101010.toInt()
    }
}
