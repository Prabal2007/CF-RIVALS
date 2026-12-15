package com.example.cfrivals.Fragments

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.cfrivals.Models.RatingEvent
import com.example.cfrivals.R
import com.google.android.material.color.MaterialColors
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Both histories share axes. Only actual rating events produce markers and tap targets. */
class RatingChart @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private class Point(val event: RatingEvent, val rival: Boolean) {
        var x = 0f
        var y = 0f
        fun distanceSq(px: Float, py: Float) = (px - x) * (px - x) + (py - y) * (py - y)
    }

    private val dp = resources.displayMetrics.density
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MaterialColors.getColor(this@RatingChart, R.attr.app_text_secondary)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = MaterialColors.getColor(this, R.attr.app_border)
    private val card = MaterialColors.getColor(this, R.attr.app_card)
    private val blue = context.getColor(R.color.rating_owner)
    private val purple = context.getColor(R.color.rating_rival)
    private val date = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var ownerPoints = emptyList<Point>()
    private var rivalPoints = emptyList<Point>()
    private var timeline = emptyList<Point>()
    private var active: Point? = null
    private var onPick: ((RatingEvent, Boolean) -> Unit)? = null
    private var ticks = emptyList<String>()
    private var first = ""
    private var last = ""
    private var leftX = 0f
    private var rightX = 0f
    private var topY = 0f
    private var bottomY = 0f
    private var stackedDates = false

    internal fun bind(
        owner: List<RatingEvent>, rival: List<RatingEvent>, selected: RatingEvent?,
        selectedRival: Boolean, onPick: (RatingEvent, Boolean) -> Unit
    ) {
        this.onPick = onPick
        ownerPoints = owner.map { Point(it, false) }
        rivalPoints = rival.map { Point(it, true) }
        timeline = (ownerPoints + rivalPoints).sortedBy { it.event.dateSeconds }
        active = timeline.find { it.rival == selectedRival && it.event == selected }
        isClickable = timeline.isNotEmpty()
        isFocusable = isClickable
        layoutPlot()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutPlot()

    private fun layoutPlot() {
        if (timeline.isEmpty() || width == 0) return
        val start = timeline.first().event.dateSeconds
        val end = timeline.last().event.dateSeconds
        first = date.format(Date(start * 1000L))
        last = date.format(Date(end * 1000L))
        stackedDates = first != last && text.measureText(first) + text.measureText(last) + 12 * dp >
            width - paddingLeft - paddingRight
        val line = text.fontSpacing
        val inset = maxOf(12 * dp, line / 2)
        topY = paddingTop + inset
        bottomY = height - paddingBottom - inset - 6 * dp - line * (if (stackedDates) 2 else 1)

        val low = timeline.minOf { it.event.newRating }
        val high = timeline.maxOf { it.event.newRating }
        val intervals = ((bottomY - topY) / (line * 1.3f)).toInt().coerceIn(2, 4)
        val step = listOf(25, 50, 100, 200, 250, 500, 1000, 2000, 5000)
            .firstOrNull { it * intervals >= high - low } ?: ceil((high - low) / intervals.toDouble()).toInt()
        val minTick = floor(low.toDouble() / step).toInt() * step
        val maxTick = ceil(high.toDouble() / step).toInt() * step
        val min = if (maxTick - minTick < 2 * step) minTick - step else minTick
        val max = if (maxTick - minTick < 2 * step) maxTick + step else maxTick
        ticks = (min..max step step).map { it.toString() }
        leftX = paddingLeft + ticks.maxOf { text.measureText(it) } + 14 * dp
        rightX = width - paddingRight - 11 * dp
        for (point in timeline) {
            val x = if (start == end) 0.5 else (point.event.dateSeconds - start).toDouble() / (end - start)
            point.x = leftX + x.toFloat() * (rightX - leftX)
            point.y = bottomY - (bottomY - topY) * (point.event.newRating - min) / (max - min)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (timeline.isEmpty() || rightX <= leftX || bottomY <= topY) return
        ink.color = grid
        ink.strokeWidth = dp
        text.textAlign = Paint.Align.RIGHT
        val offset = (text.ascent() + text.descent()) / 2
        for ((index, label) in ticks.withIndex()) {
            val y = bottomY - (bottomY - topY) * index / ticks.lastIndex
            canvas.drawLine(leftX, y, rightX, y, ink)
            canvas.drawText(label, leftX - 14 * dp, y - offset, text)
        }
        val baseline = height - paddingBottom - text.descent()
        if (first == last) {
            text.textAlign = Paint.Align.CENTER
            canvas.drawText(first, (leftX + rightX) / 2, baseline, text)
        } else {
            canvas.drawText(last, (width - paddingRight).toFloat(), baseline, text)
            text.textAlign = Paint.Align.LEFT
            canvas.drawText(first, paddingLeft.toFloat(), baseline - (if (stackedDates) text.fontSpacing else 0f), text)
        }
        drawSeries(canvas, rivalPoints, purple)
        drawSeries(canvas, ownerPoints, blue)
        active?.let { point ->
            ink.style = Paint.Style.STROKE
            ink.color = card
            ink.strokeWidth = 5 * dp
            canvas.drawCircle(point.x, point.y, 8 * dp, ink)
            ink.color = if (point.rival) purple else blue
            ink.strokeWidth = 2.5f * dp
            canvas.drawCircle(point.x, point.y, 8 * dp, ink)
            ink.style = Paint.Style.FILL
        }
    }

    private fun drawSeries(canvas: Canvas, series: List<Point>, color: Int) {
        ink.color = color
        ink.strokeWidth = 1.8f * dp
        val radius = (if (timeline.size > 45) 2f else 3.5f) * dp
        var previous: Point? = null
        for (p in series) {
            previous?.let { canvas.drawLine(it.x, it.y, p.x, p.y, ink) }
            // A larger square behind the circle keeps both visible at identical coordinates.
            if (p.rival) {
                val r = radius + dp
                canvas.drawRect(p.x - r, p.y - r, p.x + r, p.y + r, ink)
            } else canvas.drawCircle(p.x, p.y, radius, ink)
            previous = p
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var tapping = false
    private var tapped: Point? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || timeline.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                tapping = true
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) tapping = false
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> tapping = false
            MotionEvent.ACTION_UP -> if (tapping) {
                val closest = timeline.minBy { it.distanceSq(event.x, event.y) }
                val current = active
                tapped = if (current != null && current.x == closest.x && current.y == closest.y) {
                    timeline.drop(timeline.indexOf(current) + 1).firstOrNull {
                        it.x == closest.x && it.y == closest.y
                    } ?: closest
                } else closest
                performClick()
                tapping = false
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        if (timeline.isEmpty()) return false
        val current = active?.let { timeline.indexOf(it) } ?: -1
        val point = tapped ?: timeline[(current + 1) % timeline.size]
        tapped = null
        super.performClick()
        onPick?.invoke(point.event, point.rival)
        return true
    }
}
