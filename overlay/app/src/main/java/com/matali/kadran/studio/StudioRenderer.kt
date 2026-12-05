package com.matali.kadran.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Calendar
import java.util.Locale

/** Açılmış bir kadranı örnek bir anda (10:08:36) saatte görüneceğine yakın çizer. */
object StudioRenderer {

    fun sample(): Calendar = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 8); set(Calendar.SECOND, 36)
    }

    /** Sayı katmanları için örnek değerler (Huawei değer kodu → değer). */
    private fun numberValue(source: Int, c: Calendar): Int = when (source) {
        0 -> 6420; 1 -> 320; 2 -> 72; 9 -> 80
        12 -> c.get(Calendar.HOUR_OF_DAY); 13 -> c.get(Calendar.MINUTE); 14 -> c.get(Calendar.SECOND)
        else -> 0
    }

    private fun digitIndex(source: Int, c: Calendar, count: Int): Int {
        val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE); val s = c.get(Calendar.SECOND)
        val d = c.get(Calendar.DAY_OF_MONTH)
        val v = when (source) {
            59 -> h / 10; 60 -> h % 10; 61 -> m / 10; 62 -> m % 10; 63 -> s / 10; 64 -> s % 10
            70 -> d / 10; 71 -> d % 10
            51 -> c.get(Calendar.MONTH)
            52 -> (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
            else -> 0
        }
        return if (count <= 0) 0 else v.coerceIn(0, count - 1)
    }

    private fun handAngle(e: Element, c: Calendar): Float {
        val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE); val s = c.get(Calendar.SECOND)
        return when (e.source) {
            150, 151 -> (h % 12) * 30f + m * 0.5f
            152, 153 -> m * 6f + s * 0.1f
            154 -> s * 6f
            else -> {
                val from = Proto.int(e.body, 4); val to = Proto.int(e.body, 5)
                from + (to - from) * 0.6f
            }
        }
    }

    fun render(doc: HwtDocument, size: Int = doc.size, cal: Calendar = sample(), skip: Element? = null, only: ((Element) -> Boolean)? = null): Bitmap {
        val s = doc.size
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFF000000.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (e in doc.elements) {
            if (e === skip || e.widget === skip && skip != null) continue
            if (only != null && !only(e)) continue
            runCatching { draw(canvas, doc, e, cal, p) }
        }
        val round = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        Canvas(round).apply {
            val mask = Paint(Paint.ANTI_ALIAS_FLAG)
            drawCircle(s / 2f, s / 2f, s / 2f, mask)
            mask.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            drawBitmap(out, 0f, 0f, mask)
        }
        return if (size == s) round else Bitmap.createScaledBitmap(round, size, size, true)
    }

    private fun img(doc: HwtDocument, i: Int?): Bitmap? = i?.let { doc.images.getOrNull(it)?.bitmap() }

    private fun draw(canvas: Canvas, doc: HwtDocument, e: Element, c: Calendar, p: Paint) {
        val refs = e.imageRefs()
        when (e.kind) {
            Kind.IMAGE -> img(doc, refs.firstOrNull())?.let { canvas.drawBitmap(it, e.x.toFloat(), e.y.toFloat(), p) }
            Kind.DIGIT -> img(doc, refs.getOrNull(digitIndex(e.source, c, refs.size)))?.let {
                canvas.drawBitmap(it, e.x.toFloat(), e.y.toFloat(), p)
            }
            Kind.NUMBER -> {
                val digits = refs.take(10).map { img(doc, it) }
                if (digits.isEmpty() || digits[0] == null) return
                val text = numberValue(e.source, c).toString()
                val w = digits[0]!!.width
                val total = w * text.length
                val align = Proto.int(e.body, 4)
                var x = when (align) { 1 -> e.x - total / 2; 2 -> e.x - total; else -> e.x }
                val y = if (align == 1) e.y - digits[0]!!.height / 2 else e.y
                for (ch in text) {
                    digits.getOrNull(ch - '0')?.let { canvas.drawBitmap(it, x.toFloat(), y.toFloat(), p) }
                    x += w
                }
            }
            Kind.HAND -> {
                val b = img(doc, refs.firstOrNull()) ?: return
                val cx = e.x + e.rectW / 2f
                val cy = e.y + e.rectH / 2f
                val (px, py) = e.pivot()
                canvas.save()
                canvas.rotate(handAngle(e, c), cx, cy)
                canvas.drawBitmap(b, cx - px, cy - py, p)
                canvas.restore()
            }
            Kind.BAR -> {
                val b = img(doc, refs.firstOrNull()) ?: return
                canvas.save()
                canvas.clipRect(e.x.toFloat(), e.y.toFloat(), e.x + b.width * 0.6f, (e.y + b.height).toFloat())
                canvas.drawBitmap(b, e.x.toFloat(), e.y.toFloat(), p)
                canvas.restore()
            }
            Kind.ARC -> {
                val b = img(doc, refs.firstOrNull()) ?: return
                val from = Proto.int(e.body, 6).toFloat(); val to = Proto.int(e.body, 7).toFloat()
                val centre = Proto.sub(e.body, 3)
                val cx = centre?.let { Proto.int(it, 1).toFloat() } ?: (e.x + b.width / 2f)
                val cy = centre?.let { Proto.int(it, 2).toFloat() } ?: (e.y + b.height / 2f)
                val r = maxOf(b.width, b.height).toFloat()
                val path = Path().apply {
                    moveTo(cx, cy)
                    arcTo(RectF(cx - r, cy - r, cx + r, cy + r), from - 90f, (to - from) * 0.6f)
                    close()
                }
                canvas.save()
                canvas.clipPath(path)
                canvas.drawBitmap(b, e.x.toFloat(), e.y.toFloat(), p)
                canvas.restore()
            }
            Kind.TEXT -> {
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = e.textColor(); textSize = (e.rectH * 0.7f).coerceIn(10f, 80f)
                    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                    textAlign = when (Proto.int(e.body, 4)) { 1 -> Paint.Align.CENTER; 2 -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
                }
                val text = when (e.source) {
                    231 -> String.format(Locale.getDefault(), "%ta", c).uppercase(Locale.getDefault())
                    else -> "12:34"
                }
                val x = when (tp.textAlign) { Paint.Align.CENTER -> e.x + e.rectW / 2f; Paint.Align.RIGHT -> (e.x + e.rectW).toFloat(); else -> e.x.toFloat() }
                val fm = tp.fontMetrics
                canvas.drawText(text, x, e.y + e.rectH / 2f - (fm.ascent + fm.descent) / 2, tp)
            }
            else -> {}
        }
    }

    /** Parçanın ekrandaki yaklaşık kutusu (dokunarak seçmek için). */
    fun bounds(doc: HwtDocument, e: Element): RectF {
        val refs = e.imageRefs()
        val first = refs.firstOrNull()?.let { doc.images.getOrNull(it) }
        val w = first?.width ?: 0
        val h = first?.height ?: 0
        return when (e.kind) {
            Kind.IMAGE, Kind.DIGIT -> RectF(e.x.toFloat(), e.y.toFloat(), (e.x + w).toFloat(), (e.y + h).toFloat())
            Kind.NUMBER -> {
                val places = mapOf(0 to 5, 1 to 4, 2 to 3, 9 to 3)[e.source] ?: 2
                val tw = w * places
                when (Proto.int(e.body, 4)) {
                    1 -> RectF(e.x - tw / 2f, e.y - h / 2f, e.x + tw / 2f, e.y + h / 2f)
                    2 -> RectF((e.x - tw).toFloat(), e.y.toFloat(), e.x.toFloat(), (e.y + h).toFloat())
                    else -> RectF(e.x.toFloat(), e.y.toFloat(), (e.x + tw).toFloat(), (e.y + h).toFloat())
                }
            }
            Kind.HAND -> {
                // ibrenin kendisi değil, döndüğü alanın ortası + resim boyu
                val cx = e.x + e.rectW / 2f; val cy = e.y + e.rectH / 2f
                val r = maxOf(w, h) / 2f
                RectF(cx - r, cy - r, cx + r, cy + r)
            }
            Kind.ARC, Kind.BAR -> RectF(e.x.toFloat(), e.y.toFloat(), (e.x + maxOf(w, e.rectW)).toFloat(), (e.y + maxOf(h, e.rectH)).toFloat())
            else -> RectF(e.x.toFloat(), e.y.toFloat(), (e.x + e.rectW).toFloat(), (e.y + e.rectH).toFloat())
        }
    }
}
