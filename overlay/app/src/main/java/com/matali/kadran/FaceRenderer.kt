package com.matali.kadran

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.io.File
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Bir kadranın saatte nasıl çizileceğini tarif eder. Aynı tarif hem telefondaki önizlemeyi
 * hem de .hwt dosyasını üretir, böylece ikisi birbirini tutar.
 */
class FaceSpec(val title: String) {
    /** Grup: 0 arka plan, 1 saat, 2 tarih (Huawei düzeni). */
    sealed class Layer(val group: Int)
    class ImageLayer(group: Int, val image: Bitmap, val x: Int, val y: Int) : Layer(group)
    /** Değere göre resmi seçilen katman (ör. saatin onlar basamağı). */
    class DigitLayer(group: Int, val images: List<Bitmap>, val x: Int, val y: Int, val source: Int) : Layer(group)
    /** Akrep / yelkovan. Resim saat 12'yi gösterir; pivot resmin içindeki dönme noktası. */
    class HandLayer(group: Int, val image: Bitmap, val pivotX: Int, val pivotY: Int, val source: Int) : Layer(group)
    /** Saatin kendi yazı tipiyle yazdığı metin (ör. gün adı). */
    class TextLayer(group: Int, val rect: Rect, val color: Int, val font: Int, val sizePx: Float, val source: Int) : Layer(group)

    val layers = mutableListOf<Layer>()

    companion object {
        const val SIZE = 466
        const val CENTER = SIZE / 2

        // Huawei değer kodları
        const val HOUR_TENS = 59
        const val HOUR_ONES = 60
        const val MINUTE_TENS = 61
        const val MINUTE_ONES = 62
        const val DATE_TENS = 70
        const val DATE_ONES = 71
        const val HAND_HOUR = 150
        const val HAND_MINUTE = 153
        const val HAND_SECOND = 154
        const val WEEKDAY_TEXT = 231
        /** Gün adı resmi (7 resim, Pazartesi'den başlar). */
        const val WEEKDAY = 52

        /** Saatin yerleşik yazı tipi: Roboto 26 px. */
        const val FONT_ROBOTO_26 = 149
    }
}

object FaceRenderer {
    private const val S = FaceSpec.SIZE
    private const val C = FaceSpec.CENTER

    fun typeface(font: Int): Typeface = when (font) {
        1 -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        2 -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        3 -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        4 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        else -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    fun build(context: Context, style: FaceStyle): FaceSpec {
        val spec = FaceSpec(style.name)
        val bg = background(context, style)
        val canvas = Canvas(bg)
        when (style.template) {
            FaceTemplate.PROBE -> probe(spec, style, canvas)
            FaceTemplate.DIGITAL -> digital(spec, style, canvas)
            FaceTemplate.ANALOG -> analog(spec, style, canvas)
            FaceTemplate.MINIMAL -> minimal(spec, style, canvas)
        }
        // arka plan en alta
        spec.layers.add(0, FaceSpec.ImageLayer(0, bg, 0, 0))
        return spec
    }

    // ---------------- arka plan ----------------

    private fun background(context: Context, style: FaceStyle): Bitmap {
        val bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style.bgType) {
            BackgroundType.SOLID -> c.drawColor(style.bgColor1 or 0xFF000000.toInt())
            BackgroundType.GRADIENT -> {
                p.shader = LinearGradient(0f, 0f, S.toFloat(), S.toFloat(), style.bgColor1, style.bgColor2, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, S.toFloat(), S.toFloat(), p)
            }
            BackgroundType.PHOTO -> {
                c.drawColor(Color.BLACK)
                val photo = style.photoPath?.let { path ->
                    val f = File(path)
                    if (f.exists()) decodeSampled(f, S * 2) else null
                }
                if (photo != null) {
                    val scale = max(S.toFloat() / photo.width, S.toFloat() / photo.height)
                    val w = photo.width * scale
                    val h = photo.height * scale
                    val dst = RectF((S - w) / 2f, (S - h) / 2f, (S + w) / 2f, (S + h) / 2f)
                    c.drawBitmap(photo, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                    // yazılar okunsun diye hafif karartma
                    p.shader = RadialGradient(C.toFloat(), C.toFloat(), S * 0.6f, 0x66000000, 0x22000000, Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, S.toFloat(), S.toFloat(), p)
                }
            }
        }
        return bmp
    }

    private fun decodeSampled(file: File, target: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= target && o.outHeight / (sample * 2) >= target) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    // ---------------- rakam resimleri ----------------

    private class Digits(val images: List<Bitmap>, val w: Int, val h: Int)

    /** 0-9 rakamlarını aynı boyutta, şeffaf zeminli resimler olarak çizer. */
    private fun digits(size: Float, typeface: Typeface, color: Int): Digits {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface; textSize = size; this.color = color; textAlign = Paint.Align.CENTER
        }
        var top = 0; var bottom = 0; var width = 0
        val r = Rect()
        for (d in 0..9) {
            p.getTextBounds(d.toString(), 0, 1, r)
            top = min(top, r.top); bottom = max(bottom, r.bottom)
            width = max(width, p.measureText(d.toString()).roundToInt())
        }
        val pad = 2
        val w = width + pad * 2
        val h = bottom - top + pad * 2
        val list = (0..9).map { d ->
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).drawText(d.toString(), w / 2f, (pad - top).toFloat(), p)
            b
        }
        return Digits(list, w, h)
    }

    /** İki basamaklı bir sayı (saat, dakika, gün) için iki katman ekler. Döner: toplam genişlik. */
    private fun addPair(spec: FaceSpec, group: Int, d: Digits, x: Int, y: Int, tens: Int, ones: Int, gap: Int = 0) {
        spec.layers.add(FaceSpec.DigitLayer(group, d.images, x, y, tens))
        spec.layers.add(FaceSpec.DigitLayer(group, d.images, x + d.w + gap, y, ones))
    }

    /** Pazartesi'den başlayan 7 gün adı resmi (telefon dilinde, büyük harf). */
    private fun weekdays(size: Float, color: Int): Digits {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textSize = size; this.color = color
            textAlign = Paint.Align.CENTER
        }
        val locale = Locale.getDefault()
        val sym = java.text.DateFormatSymbols.getInstance(locale).shortWeekdays
        val order = intArrayOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
        val names = order.map { sym[it].replace(".", "").uppercase(locale) }
        var top = 0; var bottom = 0; var width = 0
        val r = Rect()
        for (n in names) {
            p.getTextBounds(n, 0, n.length, r)
            top = min(top, r.top); bottom = max(bottom, r.bottom)
            width = max(width, p.measureText(n).roundToInt())
        }
        val w = width + 4
        val h = bottom - top + 4
        val list = names.map { n ->
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(b).drawText(n, w / 2f, (2 - top).toFloat(), p)
            b
        }
        return Digits(list, w, h)
    }

    private fun addWeekday(spec: FaceSpec, color: Int, size: Float, centerX: Int, top: Int) {
        val wd = weekdays(size, color)
        spec.layers.add(FaceSpec.DigitLayer(2, wd.images, centerX - wd.w / 2, top, FaceSpec.WEEKDAY))
    }

    private fun colon(canvas: Canvas, cx: Float, cy: Float, h: Int, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val r = max(4f, h * 0.06f)
        canvas.drawCircle(cx, cy - h * 0.2f, r, p)
        canvas.drawCircle(cx, cy + h * 0.2f, r, p)
    }

    // ---------------- şablonlar ----------------

    /** Deneme kadranı: sadece arka plan ve SS:DD. En az riskli yapı. */
    private fun probe(spec: FaceSpec, s: FaceStyle, bg: Canvas) {
        val d = digits(130f, typeface(s.font), s.mainColor)
        val colonW = 34
        val total = d.w * 4 + colonW
        val x0 = C - total / 2
        val y = C - d.h / 2
        addPair(spec, 1, d, x0, y, FaceSpec.HOUR_TENS, FaceSpec.HOUR_ONES)
        colon(bg, x0 + d.w * 2 + colonW / 2f, C.toFloat(), d.h, s.accentColor)
        addPair(spec, 1, d, x0 + d.w * 2 + colonW, y, FaceSpec.MINUTE_TENS, FaceSpec.MINUTE_ONES)
    }

    /** Büyük saat: saat üstte, dakika altta, renkli; altta gün. */
    private fun digital(spec: FaceSpec, s: FaceStyle, bg: Canvas) {
        val tf = typeface(s.font)
        val big = digits(150f, tf, s.mainColor)
        val bigAccent = digits(150f, tf, s.accentColor)
        val gap = 6
        val rowW = big.w * 2 + gap
        val x = C - rowW / 2
        val hourY = 150 - big.h / 2 + 12
        val minY = 300 - big.h / 2 + 4
        addPair(spec, 1, big, x, hourY, FaceSpec.HOUR_TENS, FaceSpec.HOUR_ONES, gap)
        addPair(spec, 1, bigAccent, x, minY, FaceSpec.MINUTE_TENS, FaceSpec.MINUTE_ONES, gap)
        // ince ayırıcı çizgi
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.accentColor; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND }
        bg.drawLine(C - 60f, 226f, C + 60f, 226f, line)
        if (s.showDate) {
            val small = digits(40f, typeface(0), s.mainColor)
            addPair(spec, 2, small, C - small.w, 392, FaceSpec.DATE_TENS, FaceSpec.DATE_ONES)
            addWeekday(spec, s.accentColor, 30f, C, 52)
        }
    }

    /** Analog klasik: çizgiler arka planda, akrep-yelkovan-saniye, tarih penceresi. */
    private fun analog(spec: FaceSpec, s: FaceStyle, bg: Canvas) {
        val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0)
            val major = i % 5 == 0
            val outer = 222f
            val inner = if (major) 192f else 210f
            tick.color = if (major) s.mainColor else (s.mainColor and 0x00FFFFFF) or 0x88000000.toInt()
            tick.strokeWidth = if (major) 7f else 3f
            bg.drawLine(
                C + (sin(a) * inner).toFloat(), C - (cos(a) * inner).toFloat(),
                C + (sin(a) * outer).toFloat(), C - (cos(a) * outer).toFloat(), tick,
            )
        }
        val num = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = typeface(s.font); textSize = 44f; color = s.mainColor; textAlign = Paint.Align.CENTER
        }
        val fm = num.fontMetrics
        val off = -(fm.ascent + fm.descent) / 2
        bg.drawText("12", C.toFloat(), C - 160f + off, num)
        bg.drawText("6", C.toFloat(), C + 160f + off, num)
        bg.drawText("9", C - 160f, C + off, num)
        if (!s.showDate) bg.drawText("3", C + 160f, C + off, num)

        if (s.showDate) {
            val small = digits(34f, typeface(0), 0xFF111111.toInt())
            val boxW = small.w * 2 + 12
            val boxH = small.h + 12
            val bx = C + 160 - boxW / 2
            val by = C - boxH / 2
            val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF5F5F5.toInt() }
            bg.drawRoundRect(RectF(bx.toFloat(), by.toFloat(), (bx + boxW).toFloat(), (by + boxH).toFloat()), 8f, 8f, box)
            addPair(spec, 2, small, bx + 6, by + 6, FaceSpec.DATE_TENS, FaceSpec.DATE_ONES)
        }

        spec.layers.add(hand(1, 20, 150, 26, s.mainColor, FaceSpec.HAND_HOUR, rounded = true))
        spec.layers.add(hand(1, 14, 210, 30, s.mainColor, FaceSpec.HAND_MINUTE, rounded = true))
        if (s.showSeconds) spec.layers.add(hand(1, 6, 236, 46, s.accentColor, FaceSpec.HAND_SECOND, rounded = false))
        // orta kapak (ibrelerin üstünde)
        val cap = Bitmap.createBitmap(28, 28, Bitmap.Config.ARGB_8888)
        Canvas(cap).apply {
            drawCircle(14f, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.accentColor })
            drawCircle(14f, 14f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111111.toInt() })
        }
        spec.layers.add(FaceSpec.ImageLayer(1, cap, C - 14, C - 14))
    }

    /** İbre resmi: üst uç saat 12'yi gösterir, alttan [tail] piksel kadar kuyruk vardır. */
    private fun hand(group: Int, width: Int, length: Int, tail: Int, color: Int, source: Int, rounded: Boolean): FaceSpec.HandLayer {
        val bmp = Bitmap.createBitmap(width, length, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        if (rounded) {
            val path = Path().apply {
                moveTo(width / 2f, 0f)
                lineTo(width.toFloat(), width.toFloat())
                lineTo(width * 0.8f, length.toFloat())
                lineTo(width * 0.2f, length.toFloat())
                lineTo(0f, width.toFloat())
                close()
            }
            c.drawPath(path, p)
        } else {
            c.drawRect(width * 0.25f, 0f, width * 0.75f, length.toFloat(), p)
        }
        return FaceSpec.HandLayer(group, bmp, width / 2, length - tail, source)
    }

    /** Minimal: ince halka, tek satır saat, üstte gün, altta tarih. */
    private fun minimal(spec: FaceSpec, s: FaceStyle, bg: Canvas) {
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 6f; color = s.accentColor
        }
        bg.drawCircle(C.toFloat(), C.toFloat(), 214f, ring)
        val d = digits(112f, typeface(s.font), s.mainColor)
        val colonW = 30
        val total = d.w * 4 + colonW
        val x0 = C - total / 2
        val y = C - d.h / 2
        addPair(spec, 1, d, x0, y, FaceSpec.HOUR_TENS, FaceSpec.HOUR_ONES)
        colon(bg, x0 + d.w * 2 + colonW / 2f, C.toFloat(), d.h, s.accentColor)
        addPair(spec, 1, d, x0 + d.w * 2 + colonW, y, FaceSpec.MINUTE_TENS, FaceSpec.MINUTE_ONES)
        if (s.showDate) {
            addWeekday(spec, s.accentColor, 28f, C, C - d.h / 2 - 60)
            val small = digits(38f, typeface(0), s.mainColor)
            addPair(spec, 2, small, C - small.w, C + d.h / 2 + 30, FaceSpec.DATE_TENS, FaceSpec.DATE_ONES)
        }
    }

    // ---------------- önizleme ----------------

    /** Kadranı örnek bir anda (10:08:36) saatte görüneceği gibi çizer. */
    fun preview(spec: FaceSpec, size: Int = S, round: Boolean = true, cal: Calendar = sampleTime()): Bitmap {
        val out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)
        val day = cal.get(Calendar.DAY_OF_MONTH)
        for (l in spec.layers) {
            when (l) {
                is FaceSpec.ImageLayer -> c.drawBitmap(l.image, l.x.toFloat(), l.y.toFloat(), p)
                is FaceSpec.DigitLayer -> {
                    val v = when (l.source) {
                        FaceSpec.HOUR_TENS -> hour / 10; FaceSpec.HOUR_ONES -> hour % 10
                        FaceSpec.MINUTE_TENS -> minute / 10; FaceSpec.MINUTE_ONES -> minute % 10
                        FaceSpec.DATE_TENS -> day / 10; FaceSpec.DATE_ONES -> day % 10
                        FaceSpec.WEEKDAY -> (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
                        else -> 0
                    }
                    c.drawBitmap(l.images[v.coerceIn(0, l.images.size - 1)], l.x.toFloat(), l.y.toFloat(), p)
                }
                is FaceSpec.HandLayer -> {
                    val angle = when (l.source) {
                        FaceSpec.HAND_HOUR -> (hour % 12) * 30f + minute * 0.5f
                        FaceSpec.HAND_MINUTE -> minute * 6f + second * 0.1f
                        else -> second * 6f
                    }
                    c.save()
                    c.rotate(angle, C.toFloat(), C.toFloat())
                    c.drawBitmap(l.image, (C - l.pivotX).toFloat(), (C - l.pivotY).toFloat(), p)
                    c.restore()
                }
                is FaceSpec.TextLayer -> {
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = l.color; textSize = l.sizePx; textAlign = Paint.Align.CENTER
                        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                    }
                    val text = String.format(Locale.getDefault(), "%ta", cal).uppercase(Locale.getDefault())
                    val fm = tp.fontMetrics
                    c.drawText(text, l.rect.exactCenterX(), l.rect.exactCenterY() - (fm.ascent + fm.descent) / 2, tp)
                }
            }
        }
        var result = out
        if (round) {
            val r = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
            val rc = Canvas(r)
            val mask = Paint(Paint.ANTI_ALIAS_FLAG)
            rc.drawCircle(C.toFloat(), C.toFloat(), C.toFloat(), mask)
            mask.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
            rc.drawBitmap(out, 0f, 0f, mask)
            result = r
        }
        return if (size == S) result else Bitmap.createScaledBitmap(result, size, size, true)
    }

    fun sampleTime(): Calendar = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 8); set(Calendar.SECOND, 36)
    }
}
