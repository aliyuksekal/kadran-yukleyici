package com.matali.kadran.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.min

/** Kadranı büyük gösterir; dokununca seçer, seçili parçayı sürükleyince taşır. */
class FaceCanvasView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var image: Bitmap? = null
        set(v) { field = v; invalidate() }

    /** Kadranın piksel boyu (466). */
    var faceSize = 466

    /** Seçili parçanın kutusu (kadran pikselinde). */
    var selection: RectF? = null
        set(v) { field = v; invalidate() }

    var onTap: ((Float, Float) -> Unit)? = null
    var onDragStart: (() -> Unit)? = null
    var onDrag: ((Int, Int) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null

    private val dest = RectF()
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = 0x55888888 }
    private val sel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f; color = 0xFF4FD1C5.toInt()
        pathEffect = DashPathEffect(floatArrayOf(14f, 8f), 0f)
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, width)
    }

    private fun scale() = dest.width() / faceSize

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat() - 8f
        dest.set((width - s) / 2, (height - s) / 2, (width + s) / 2, (height + s) / 2)
        canvas.drawOval(dest, ring)
        image?.let { canvas.drawBitmap(it, null, dest, bmp) }
        selection?.let {
            val k = scale()
            canvas.drawRect(dest.left + it.left * k - 4, dest.top + it.top * k - 4, dest.left + it.right * k + 4, dest.top + it.bottom * k + 4, sel)
        }
    }

    private var downX = 0f; private var downY = 0f
    private var lastFx = 0f; private var lastFy = 0f
    private var accX = 0f; private var accY = 0f
    private var dragging = false
    private var moved = false

    private fun toFace(x: Float, y: Float) = ((x - dest.left) / scale()) to ((y - dest.top) / scale())

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; moved = false
                val (fx, fy) = toFace(e.x, e.y)
                lastFx = fx; lastFy = fy; accX = 0f; accY = 0f
                // seçili parçanın üstünde başlayan dokunuş sürükleme olur
                dragging = selection?.let { r ->
                    val pad = 16f / scale()
                    fx in (r.left - pad)..(r.right + pad) && fy in (r.top - pad)..(r.bottom + pad)
                } ?: false
                if (dragging) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && (abs(e.x - downX) > 12 || abs(e.y - downY) > 12)) {
                    moved = true
                    if (dragging) onDragStart?.invoke()
                }
                if (moved && dragging) {
                    val (fx, fy) = toFace(e.x, e.y)
                    accX += fx - lastFx; accY += fy - lastFy
                    lastFx = fx; lastFy = fy
                    val dx = accX.toInt(); val dy = accY.toInt()
                    if (dx != 0 || dy != 0) {
                        accX -= dx; accY -= dy
                        onDrag?.invoke(dx, dy)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) {
                    val (fx, fy) = toFace(e.x, e.y)
                    onTap?.invoke(fx, fy)
                } else if (dragging) onDragEnd?.invoke()
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> { if (dragging && moved) onDragEnd?.invoke(); dragging = false }
        }
        return true
    }
}
