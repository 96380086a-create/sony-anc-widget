package com.ancwidget.sony

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 10-band equalizer chart (-6..+6) drawn as short horizontal bars, like Sound Connect.
 * In edit mode each band can be dragged up/down.
 */
class EqChartView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var bands: List<Int> = List(10) { 0 }
        set(value) { field = value; invalidate() }
    var dimmed = false
        set(value) { field = value; invalidate() }
    var editable = false
        set(value) { field = value; invalidate() }
    /** Called while dragging (final=false) and on release (final=true). */
    var onBandsChanged: ((List<Int>, Boolean) -> Unit)? = null
    /** Horizontal swipe outside edit mode: +1 = next, -1 = previous. */
    var onSwipe: ((Int) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6E8E8.toInt(); strokeWidth = 1f * d }
    private val zero = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFBFC2C2.toInt(); strokeWidth = 1f * d }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB0B3B3.toInt(); strokeWidth = 1f * d }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2.2f * d; strokeCap = Paint.Cap.BUTT }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x334058B1 }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * sp; textAlign = Paint.Align.CENTER }
    private val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f * sp; textAlign = Paint.Align.RIGHT }

    private val left get() = 34f * d
    private val right get() = width - 8f * d
    private val top get() = 6f * d
    private val bottom get() = height - 24f * d
    private fun colX(i: Int) = left + (right - left) * (i + 0.5f) / 10f
    private fun valueY(v: Int) = top + (bottom - top) * (6 - v) / 12f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize((104 * d).toInt(), heightMeasureSpec))
    }

    override fun onDraw(c: Canvas) {
        val text = if (dimmed) 0xFFB5B8B8.toInt() else 0xFF5A5D5E.toInt()
        label.color = text
        axis.color = text
        // horizontal guides at +6 / -6 and the zero line
        c.drawLine(left, valueY(6), right, valueY(6), grid)
        c.drawLine(left, valueY(-6), right, valueY(-6), grid)
        c.drawLine(left, valueY(0), right, valueY(0), zero)
        // dotted vertical scale
        for (v in -6..6) {
            val y = valueY(v)
            c.drawLine(left - 4 * d, y, left - (if (v % 6 == 0) 9 else 6) * d, y, tick)
        }
        val fm = axis.fontMetrics
        val mid = -(fm.ascent + fm.descent) / 2
        c.drawText("+6", left - 12 * d, valueY(6) + mid, axis)
        c.drawText("0", left - 12 * d, valueY(0) + mid, axis)
        c.drawText("-6", left - 12 * d, valueY(-6) + mid, axis)

        val half = (right - left) / 10f * 0.33f
        bar.color = if (dimmed) 0xFFA7A8A8.toInt() else 0xFF212121.toInt()
        for (i in 0 until 10) {
            val x = colX(i)
            val v = bands.getOrElse(i) { 0 }.coerceIn(-6, 6)
            val y = valueY(v)
            if (editable) c.drawRoundRect(x - half - 3 * d, top, x + half + 3 * d, bottom, 6 * d, 6 * d, handle)
            c.drawLine(x - half, y, x + half, y, bar)
            c.drawText(EqPresets.bandLabels[i], x, height - 6f * d, label)
        }
    }

    private var dragBand = -1
    val dragging: Boolean get() = dragBand >= 0
    private var downX = 0f
    private var downY = 0f
    private var working: MutableList<Int>? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                dragBand = if (editable) ((e.x - left) / ((right - left) / 10f)).toInt().takeIf { it in 0..9 } ?: -1 else -1
                working = bands.toMutableList()
                if (editable) parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragBand >= 0) {
                    val v = (6 - (e.y - top) / (bottom - top) * 12f).roundToInt().coerceIn(-6, 6)
                    val w = working ?: return true
                    if (w[dragBand] != v) {
                        w[dragBand] = v
                        bands = w.toList()
                        onBandsChanged?.invoke(bands, false)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (dragBand >= 0) {
                    onBandsChanged?.invoke(bands, true)
                } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                    val dx = e.x - downX
                    if (abs(dx) > 48 * d && abs(dx) > abs(e.y - downY)) onSwipe?.invoke(if (dx < 0) 1 else -1)
                }
                dragBand = -1
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
