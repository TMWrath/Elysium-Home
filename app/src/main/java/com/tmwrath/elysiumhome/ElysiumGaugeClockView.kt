package com.tmwrath.elysiumhome

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import java.util.Calendar
import kotlin.math.min

/** Frameless temporal gauge clock: three live columns for hours, minutes, and seconds. */
class ElysiumGaugeClockView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val calendar = Calendar.getInstance()
    private val rect = RectF()
    private var previewTime: IntArray? = null

    // Shared-motion state: every clock widget advances on the same wall-clock second
    // boundary and eases each column's fill through its step instead of snapping
    // (ElysiumClockMotion). Fills never drain backwards — a rollover discharges instantly.
    private var displayHourProgress = 0f
    private var displayMinuteProgress = 0f
    private var displaySecondProgress = 0f
    private var fromHourProgress = 0f
    private var fromMinuteProgress = 0f
    private var fromSecondProgress = 0f
    private var toHourProgress = 0f
    private var toMinuteProgress = 0f
    private var toSecondProgress = 0f
    private var animStartElapsed = 0L
    private var lastTickSecond = -1L
    private var lastReadout: GaugeClockReadout? = null

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = false
    }

    fun setPreviewTime(hour24: Int, minute: Int, second: Int) {
        previewTime = intArrayOf(hour24, minute, second, 0)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postInvalidateOnAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow && previewTime == null) postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        var gliding = false
        var readout: GaugeClockReadout
        val preview = previewTime
        if (preview != null) {
            readout = ElysiumGaugeClockMechanism.readout(preview[0], preview[1], preview[2])
            displayHourProgress = readout.hourProgress
            displayMinuteProgress = readout.minuteProgress
            displaySecondProgress = readout.secondProgress
        } else {
            val nowWall = System.currentTimeMillis()
            val tick = nowWall / ElysiumClockMotion.TICK_MS
            calendar.timeInMillis = nowWall
            if (tick != lastTickSecond || lastReadout == null) {
                readout = ElysiumGaugeClockMechanism.readout(
                    calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), calendar.get(Calendar.SECOND))
                lastReadout = readout
                if (lastTickSecond < 0) {
                    // First appearance settles instantly; later updates glide from where we are.
                    fromHourProgress = readout.hourProgress; toHourProgress = fromHourProgress
                    fromMinuteProgress = readout.minuteProgress; toMinuteProgress = fromMinuteProgress
                    fromSecondProgress = readout.secondProgress; toSecondProgress = fromSecondProgress
                } else {
                    // A rollover discharges instantly; every ordinary step glides up.
                    fromHourProgress = if (readout.hourProgress < displayHourProgress) readout.hourProgress else displayHourProgress
                    fromMinuteProgress = if (readout.minuteProgress < displayMinuteProgress) readout.minuteProgress else displayMinuteProgress
                    fromSecondProgress = if (readout.secondProgress < displaySecondProgress) readout.secondProgress else displaySecondProgress
                    toHourProgress = readout.hourProgress
                    toMinuteProgress = readout.minuteProgress
                    toSecondProgress = readout.secondProgress
                }
                animStartElapsed = SystemClock.elapsedRealtime()
                lastTickSecond = tick
            } else {
                readout = lastReadout!!
            }
            val fraction = ElysiumClockMotion.glideFraction(animStartElapsed, SystemClock.elapsedRealtime())
            displayHourProgress = ElysiumClockMotion.glideValue(fromHourProgress, toHourProgress, fraction)
            displayMinuteProgress = ElysiumClockMotion.glideValue(fromMinuteProgress, toMinuteProgress, fraction)
            displaySecondProgress = ElysiumClockMotion.glideValue(fromSecondProgress, toSecondProgress, fraction)
            gliding = fraction < 1f
        }
        val scale = min(width / 360f, height / 250f)
        val contentWidth = min(width * .94f, 342f * scale)
        val contentHeight = min(height * .94f, 232f * scale)
        val left = (width - contentWidth) / 2f
        val top = (height - contentHeight) / 2f
        val gap = 10f * scale
        val columnWidth = (contentWidth - gap * 2f) / 3f

        drawColumn(canvas, left, top, columnWidth, contentHeight, "HOUR", readout.hour, displayHourProgress, scale)
        drawColumn(canvas, left + columnWidth + gap, top, columnWidth, contentHeight, "MIN", readout.minute, displayMinuteProgress, scale)
        drawColumn(canvas, left + (columnWidth + gap) * 2f, top, columnWidth, contentHeight, "SEC", readout.second, displaySecondProgress, scale)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 10f * scale
        textPaint.letterSpacing = .18f
        textPaint.color = Color.rgb(153, 166, 171)
        canvas.drawText("TEMPORAL GAUGE", left + 2f * scale, top + contentHeight + 13f * scale, textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = CYAN
        canvas.drawText(readout.period, left + contentWidth - 2f * scale, top + contentHeight + 13f * scale, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.letterSpacing = 0f

        if (previewTime == null) {
            ElysiumClockMotion.scheduleNext(this, gliding, System.currentTimeMillis())
        }
    }

    private fun drawColumn(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        label: String,
        value: String,
        progress: Float,
        scale: Float,
    ) {
        val radius = 9f * scale
        rect.set(left, top, left + width, top + height)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(left, top, left, top + height,
            intArrayOf(Color.argb(220, 17, 23, 26), Color.argb(232, 3, 7, 9)), null, Shader.TileMode.CLAMP)
        paint.setShadowLayer(7f * scale, 0f, 3f * scale, Color.argb(180, 0, 0, 0))
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.clearShadowLayer()
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * scale
        paint.color = Color.argb(105, 186, 205, 211)
        canvas.drawRoundRect(rect, radius, radius, paint)

        textPaint.textSize = 9f * scale
        textPaint.letterSpacing = .14f
        textPaint.color = Color.rgb(148, 163, 168)
        canvas.drawText(label, left + width / 2f, top + 21f * scale, textPaint)

        textPaint.textSize = 34f * scale
        textPaint.letterSpacing = .02f
        textPaint.color = Color.rgb(236, 243, 245)
        canvas.drawText(value, left + width / 2f, top + 62f * scale, textPaint)

        val trackTop = top + 76f * scale
        val trackBottom = top + height - 35f * scale
        val trackWidth = 12f * scale
        val trackLeft = left + (width - trackWidth) / 2f
        rect.set(trackLeft, trackTop, trackLeft + trackWidth, trackBottom)
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(4, 11, 14)
        canvas.drawRoundRect(rect, trackWidth / 2f, trackWidth / 2f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * scale
        paint.color = Color.argb(125, 116, 151, 160)
        canvas.drawRoundRect(rect, trackWidth / 2f, trackWidth / 2f, paint)

        val clamped = progress.coerceIn(0f, 1f)
        val fillTop = trackBottom - (trackBottom - trackTop) * clamped
        rect.set(trackLeft + 2f * scale, fillTop, trackLeft + trackWidth - 2f * scale, trackBottom - 2f * scale)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, fillTop, 0f, trackBottom,
            intArrayOf(Color.rgb(110, 244, 255), CYAN, Color.rgb(0, 104, 122)), null, Shader.TileMode.CLAMP)
        paint.setShadowLayer(7f * scale, 0f, 0f, Color.argb(190, 0, 221, 245))
        canvas.drawRoundRect(rect, trackWidth / 2f, trackWidth / 2f, paint)
        paint.clearShadowLayer()
        paint.shader = null

        textPaint.textSize = 12f * scale
        textPaint.letterSpacing = .04f
        textPaint.color = CYAN
        canvas.drawText("${(clamped * 100).toInt()}%", left + width / 2f, top + height - 13f * scale, textPaint)
        textPaint.letterSpacing = 0f
    }

    companion object {
        private val CYAN = Color.rgb(0, 218, 241)
    }
}
