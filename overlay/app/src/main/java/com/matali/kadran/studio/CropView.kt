package com.matali.kadran.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Kırpma alanı: resim iki parmakla büyütülür/küçültülür/döndürülür, tek parmakla kaydırılır.
 * Çerçeve oranı serbestse köşelerinden çekilerek boyutlandırılır.
 */
class CropView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var bitmap: Bitmap? = null
        set(v) { field = v; fitPending = true; invalidate() }

    /** Genişlik/yükseklik oranı; null = serbest. */
    var aspect: Float? = 1f
        set(v) { field = v; resetFrame(); invalidate() }

    /** Daire maskesi göster (tam ekran kadran için). */
    var circle = false
        set(v) { field = v; invalidate() }

    val frame = RectF()
    private val matrix = Matrix()
    private var fitPending = true

    private val dim = Paint().apply { color = 0xAA000000.toInt() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFFFFFFFF.toInt() }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = 0x88FFFFFF.toInt() }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4FD1C5.toInt() }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        resetFrame(); fitPending = true
    }

    private fun resetFrame() {
        if (width == 0) return
        val pad = 32f * resources.displayMetrics.density / 2
        val aw = width - pad * 2; val ah = height - pad * 2
        val a = aspect ?: (frame.width().takeIf { it > 0 }?.let { it / frame.height() } ?: 1f)
        val fw: Float; val fh: Float
        if (aw / ah > a) { fh = ah; fw = ah * a } else { fw = aw; fh = aw / a }
        frame.set((width - fw) / 2, (height - fh) / 2, (width + fw) / 2, (height + fh) / 2)
    }

    /** Resmi çerçeveyi dolduracak şekilde ortalar. */
    fun fit() {
        val b = bitmap ?: return
        if (frame.isEmpty) resetFrame()
        matrix.reset()
        val s = max(frame.width() / b.width, frame.height() / b.height)
        matrix.postScale(s, s)
        matrix.postTranslate(frame.centerX() - b.width * s / 2, frame.centerY() - b.height * s / 2)
        invalidate()
    }

    fun rotate90() { matrix.postRotate(90f, frame.centerX(), frame.centerY()); invalidate() }

    fun flip() { matrix.postScale(-1f, 1f, frame.centerX(), frame.centerY()); invalidate() }

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        if (fitPending && width > 0) { fitPending = false; fit() }
        canvas.drawBitmap(b, matrix, bmpPaint)
        // karartma
        val path = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            if (circle) addOval(frame, Path.Direction.CW) else addRect(frame, Path.Direction.CW)
        }
        canvas.drawPath(path, dim)
        canvas.drawRect(frame, line)
        if (circle) canvas.drawOval(frame, line)
        for (i in 1..2) {
            val x = frame.left + frame.width() * i / 3; val y = frame.top + frame.height() * i / 3
            canvas.drawLine(x, frame.top, x, frame.bottom, grid)
            canvas.drawLine(frame.left, y, frame.right, y, grid)
        }
        if (aspect == null) {
            val r = 9f * resources.displayMetrics.density
            for (cx in floatArrayOf(frame.left, frame.right)) for (cy in floatArrayOf(frame.top, frame.bottom)) canvas.drawCircle(cx, cy, r, handle)
        }
    }

    // ---------------- dokunma ----------------

    private var lastX = 0f; private var lastY = 0f
    private var lastDist = 0f; private var lastAngle = 0f
    private var lastMidX = 0f; private var lastMidY = 0f
    private var corner = -1

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y
                corner = if (aspect == null) hitCorner(e.x, e.y) else -1
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) {
                corner = -1
                lastDist = dist(e); lastAngle = angle(e)
                lastMidX = (e.getX(0) + e.getX(1)) / 2; lastMidY = (e.getY(0) + e.getY(1)) / 2
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val d = dist(e); val a = angle(e)
                    val mx = (e.getX(0) + e.getX(1)) / 2; val my = (e.getY(0) + e.getY(1)) / 2
                    if (lastDist > 0) matrix.postScale(d / lastDist, d / lastDist, mx, my)
                    matrix.postRotate(a - lastAngle, mx, my)
                    matrix.postTranslate(mx - lastMidX, my - lastMidY)
                    lastDist = d; lastAngle = a; lastMidX = mx; lastMidY = my
                } else if (corner >= 0) {
                    moveCorner(e.x, e.y)
                } else {
                    matrix.postTranslate(e.x - lastX, e.y - lastY)
                    lastX = e.x; lastY = e.y
                }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // kalan parmakla kaydırmaya devam
                val keep = if (e.actionIndex == 0) 1 else 0
                lastX = e.getX(keep); lastY = e.getY(keep)
                lastDist = 0f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> corner = -1
        }
        return true
    }

    private fun dist(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
    private fun angle(e: MotionEvent) = Math.toDegrees(atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())).toFloat()

    private fun hitCorner(x: Float, y: Float): Int {
        val r = 32f * resources.displayMetrics.density
        val pts = listOf(frame.left to frame.top, frame.right to frame.top, frame.left to frame.bottom, frame.right to frame.bottom)
        return pts.indexOfFirst { (cx, cy) -> hypot(x - cx, y - cy) < r }
    }

    private fun moveCorner(x: Float, y: Float) {
        val min = 48f * resources.displayMetrics.density
        val cx = x.coerceIn(0f, width.toFloat()); val cy = y.coerceIn(0f, height.toFloat())
        when (corner) {
            0 -> { frame.left = min(cx, frame.right - min); frame.top = min(cy, frame.bottom - min) }
            1 -> { frame.right = max(cx, frame.left + min); frame.top = min(cy, frame.bottom - min) }
            2 -> { frame.left = min(cx, frame.right - min); frame.bottom = max(cy, frame.top + min) }
            3 -> { frame.right = max(cx, frame.left + min); frame.bottom = max(cy, frame.top + min) }
        }
    }

    /** Çerçevenin içini outW×outH boyutunda (şeffaf zeminli) resim olarak verir. */
    fun crop(outW: Int, outH: Int): Bitmap? {
        val b = bitmap ?: return null
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val m = Matrix(matrix)
        m.postTranslate(-frame.left, -frame.top)
        m.postScale(outW / frame.width(), outH / frame.height())
        val c = Canvas(out)
        if (circle) {
            c.save()
            c.clipPath(Path().apply { addOval(RectF(0f, 0f, outW.toFloat(), outH.toFloat()), Path.Direction.CW) })
        }
        c.drawBitmap(b, m, bmpPaint)
        if (circle) c.restore()
        return out
    }

    /** Çerçevede kaç kaynak pikseli var (çıktı boyutunu makul tutmak için). */
    fun sourcePixelsAcross(): Float {
        val v = FloatArray(9); matrix.getValues(v)
        val scale = hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y])
        return frame.width() / scale
    }
}
