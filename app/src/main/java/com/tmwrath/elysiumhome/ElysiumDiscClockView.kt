package com.tmwrath.elysiumhome

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Elysium's self-owned mechanical clock: three live, opposing discs under fixed instrument chrome. */
class ElysiumDiscClockView(context: Context, private val showReadout: Boolean = false) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(232, 238, 241)
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
    }
    private val calendar = Calendar.getInstance()
    private var previewTime: IntArray? = null

    // Shared-motion state: every clock widget advances on the same wall-clock second
    // boundary and eases each disc through its step instead of snapping (ElysiumClockMotion).
    private var displayHour = 0f
    private var displayMinute = 0f
    private var displaySecond = 0f
    private var fromHour = 0f
    private var fromMinute = 0f
    private var fromSecond = 0f
    private var toHour = 0f
    private var toMinute = 0f
    private var toSecond = 0f
    private var animStartElapsed = 0L
    private var lastTickSecond = -1L
    private var lastReadout: DiscClockReadout? = null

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
        val containerSide = min(width.toFloat(), height.toFloat())
        if (containerSide <= 0f) return
        val side = containerSide * DiscClockVisualPolicy.faceDiameterFraction
        val scale = side / 360f
        val cx = width / 2f
        val cy = height / 2f + containerSide * DiscClockVisualPolicy.centerYOffsetFraction
        val radius = side * 0.445f

        canvas.save()
        drawDropShadow(canvas, cx, cy, radius)
        drawOuterCase(canvas, cx, cy, radius)

        var gliding = false
        val preview = previewTime
        if (preview != null) {
            lastReadout = ElysiumDiscClockMechanism.readout(preview[0], preview[1], preview[2])
            val pose = ElysiumDiscClockMechanism.pose(preview[0], preview[1], preview[2], preview[3])
            displayHour = pose.hourDegrees.toFloat()
            displayMinute = pose.minuteDegrees.toFloat()
            displaySecond = pose.secondDegrees.toFloat()
        } else {
            val nowWall = System.currentTimeMillis()
            val tick = nowWall / ElysiumClockMotion.TICK_MS
            calendar.timeInMillis = nowWall
            if (tick != lastTickSecond) {
                val hour = calendar.get(Calendar.HOUR_OF_DAY)
                val minute = calendar.get(Calendar.MINUTE)
                val second = calendar.get(Calendar.SECOND)
                val target = ElysiumDiscClockMechanism.tickPose(hour, minute, second)
                if (lastTickSecond < 0) {
                    // First appearance settles instantly; later updates glide from where we are.
                    fromHour = target.hourDegrees.toFloat(); toHour = fromHour
                    fromMinute = target.minuteDegrees.toFloat(); toMinute = fromMinute
                    fromSecond = target.secondDegrees.toFloat(); toSecond = fromSecond
                } else {
                    fromHour = displayHour; fromMinute = displayMinute; fromSecond = displaySecond
                    toHour = target.hourDegrees.toFloat()
                    toMinute = target.minuteDegrees.toFloat()
                    toSecond = target.secondDegrees.toFloat()
                }
                animStartElapsed = SystemClock.elapsedRealtime()
                lastTickSecond = tick
                lastReadout = ElysiumDiscClockMechanism.readout(hour, minute, second)
            }
            val fraction = ElysiumClockMotion.glideFraction(animStartElapsed, SystemClock.elapsedRealtime())
            displayHour = ElysiumClockMotion.glideDegrees(fromHour, toHour, fraction)
            displayMinute = ElysiumClockMotion.glideDegrees(fromMinute, toMinute, fraction)
            displaySecond = ElysiumClockMotion.glideDegrees(fromSecond, toSecond, fraction)
            gliding = fraction < 1f
        }
        drawDisc(canvas, cx, cy, radius * .91f, radius * .70f, displayHour, 12, 1, scale, false)
        drawDisc(canvas, cx, cy, radius * .69f, radius * .49f, displayMinute, 60, 5, scale, true)
        drawDisc(canvas, cx, cy, radius * .48f, radius * .27f, displaySecond, 60, 5, scale, false)
        drawCenterHub(canvas, cx, cy, radius * .265f, scale)
        lastReadout?.let { if (showReadout) drawReadoutHousing(canvas, cx, cy, radius, scale, it) }
        canvas.restore()

        if (previewTime == null) {
            ElysiumClockMotion.scheduleNext(this, gliding, System.currentTimeMillis())
        }
    }

    private fun drawDropShadow(c: Canvas, cx: Float, cy: Float, r: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(180, 0, 0, 0)
        paint.setShadowLayer(r * .08f, 0f, r * .045f, Color.BLACK)
        c.drawCircle(cx, cy, r * .96f, paint)
        paint.clearShadowLayer()
    }

    private fun drawOuterCase(c: Canvas, cx: Float, cy: Float, r: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx - r * .25f, cy - r * .3f, r * 1.25f,
            intArrayOf(Color.rgb(82, 88, 91), Color.rgb(23, 27, 29), Color.rgb(5, 7, 8)),
            floatArrayOf(0f, .62f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * .022f
        paint.color = Color.rgb(152, 159, 161)
        c.drawCircle(cx, cy, r * .975f, paint)
        paint.strokeWidth = r * .018f
        paint.color = Color.rgb(5, 7, 8)
        c.drawCircle(cx, cy, r * .925f, paint)
        for (i in 0 until 24) {
            val a = Math.toRadians(i * 15.0 - 90.0)
            val x = cx + cos(a).toFloat() * r * .94f
            val y = cy + sin(a).toFloat() * r * .94f
            paint.style = Paint.Style.FILL
            paint.color = if (i % 3 == 0) Color.rgb(155, 162, 164) else Color.rgb(50, 55, 57)
            c.drawCircle(x, y, r * if (i % 3 == 0) .013f else .007f, paint)
        }
    }

    private fun drawDisc(c: Canvas, cx: Float, cy: Float, outer: Float, inner: Float, rotation: Float,
                         divisions: Int, labelStep: Int, scale: Float, reversePrintedOrder: Boolean) {
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx, cy, outer,
            intArrayOf(Color.rgb(10, 13, 15), Color.rgb(54, 59, 62), Color.rgb(15, 18, 20)),
            floatArrayOf(inner / outer, .79f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, outer, paint)
        paint.shader = null
        paint.color = Color.rgb(7, 9, 10)
        c.drawCircle(cx, cy, inner, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * scale
        paint.color = Color.argb(180, 157, 166, 169)
        c.drawCircle(cx, cy, outer * .985f, paint)
        paint.color = Color.argb(140, 1, 2, 3)
        paint.strokeWidth = 3f * scale
        c.drawCircle(cx, cy, inner * 1.015f, paint)

        c.save()
        c.rotate(rotation, cx, cy)
        val tickOuter = outer * .955f
        val tickBand = (outer - inner)
        for (i in 0 until divisions) {
            val angle = i * 360f / divisions - 90f
            val rad = Math.toRadians(angle.toDouble())
            val major = i % labelStep == 0
            val startR = if (major) {
                DiscClockVisualPolicy.majorTickStartRadius(outer, inner)
            } else {
                tickOuter - tickBand * .12f
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (if (major) 1.8f else .75f) * scale
            paint.color = if (major) Color.rgb(203, 210, 211) else Color.rgb(105, 112, 114)
            c.drawLine(
                cx + cos(rad).toFloat() * startR, cy + sin(rad).toFloat() * startR,
                cx + cos(rad).toFloat() * tickOuter, cy + sin(rad).toFloat() * tickOuter, paint
            )
            if (major) {
                val dialValue = ElysiumDiscClockMechanism.dialValueForTick(i, divisions, reversePrintedOrder)
                val value = if (divisions == 12) ((dialValue + 11) % 12) + 1 else dialValue
                val labelAngle = DiscClockVisualPolicy.labelAngleForTick(angle)
                val lr = DiscClockVisualPolicy.labelRadius(outer, inner)
                val lrad = Math.toRadians(labelAngle.toDouble())
                textPaint.textSize = (if (divisions == 12) 15f else 10f) * scale
                textPaint.color = Color.rgb(226, 231, 232)
                val tx = cx + cos(lrad).toFloat() * lr
                val ty = cy + sin(lrad).toFloat() * lr - (textPaint.ascent() + textPaint.descent()) / 2f
                c.save()
                c.rotate(DiscClockVisualPolicy.labelOrientationOnDial(labelAngle), tx, ty)
                c.drawText(value.toString().padStart(if (divisions == 12) 1 else 2, '0'), tx, ty, textPaint)
                c.restore()
            }
        }
        c.restore()
    }

    private fun drawCenterHub(c: Canvas, cx: Float, cy: Float, r: Float, scale: Float) {
        val layout = DiscClockVisualPolicy.centerHubLayout(r)
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx - r * .3f, cy - r * .3f, r * 1.4f,
            intArrayOf(Color.rgb(44, 48, 50), Color.rgb(16, 19, 20), Color.rgb(3, 5, 6)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // Fine concentric machining grooves form the face itself.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .38f * scale
        for (i in 0 until 17) {
            val grooveR = r * (.28f + i * .035f)
            paint.color = if (i % 2 == 0) Color.argb(48, 176, 182, 183) else Color.argb(55, 0, 0, 0)
            c.drawCircle(cx, cy, grooveR, paint)
        }
        paint.strokeWidth = 1.3f * scale
        paint.color = Color.rgb(103, 110, 112)
        c.drawCircle(cx, cy, r * .94f, paint)
        paint.strokeWidth = .7f * scale
        paint.color = Color.rgb(30, 34, 35)
        c.drawCircle(cx, cy, r * .82f, paint)

        paint.strokeWidth = .8f * scale
        paint.color = Color.rgb(139, 145, 146)
        c.drawLine(cx, cy + layout.upperDatum.first, cx, cy + layout.upperDatum.second, paint)
        c.drawLine(cx, cy + layout.lowerDatum.first, cx, cy + layout.lowerDatum.second, paint)

        textPaint.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        textPaint.textSize = 14.5f * scale
        textPaint.letterSpacing = .18f
        textPaint.color = Color.rgb(225, 228, 227)
        textPaint.setShadowLayer(1.8f * scale, 0f, 1.1f * scale, Color.BLACK)
        c.drawText("ELYSIUM", cx, cy - (textPaint.ascent() + textPaint.descent()) / 2f, textPaint)
        textPaint.clearShadowLayer()
        textPaint.letterSpacing = 0f

        layout.fastenerCenters.forEach { (dx, dy) ->
            val sx = cx + dx
            val sy = cy + dy
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(sx - 1.2f * scale, sy - 1.2f * scale, 5.2f * scale,
                intArrayOf(Color.rgb(173, 179, 180), Color.rgb(35, 39, 40), Color.rgb(2, 3, 4)),
                null, Shader.TileMode.CLAMP)
            c.drawCircle(sx, sy, 5.2f * scale, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = .7f * scale
            paint.color = Color.rgb(9, 11, 12)
            c.drawCircle(sx, sy, 2.3f * scale, paint)
            c.drawLine(sx - 1.5f * scale, sy, sx + 1.5f * scale, sy, paint)
        }
        textPaint.typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
    }

    private fun drawReadoutHousing(c: Canvas, cx: Float, cy: Float, r: Float, scale: Float, readout: DiscClockReadout) {
        // Fixed tapered bridge: each stacked aperture sits over the radius of the disc it reads.
        val top = cy - r * 1.035f
        val bottom = cy - r * .17f
        val outerHalf = r * .255f
        val innerHalf = r * .13f
        val shellCrown = r * .016f
        val shell = Path().apply {
            moveTo(cx - outerHalf, top + shellCrown)
            quadTo(cx - outerHalf, top + shellCrown * .2f, cx - outerHalf * .82f, top + shellCrown * .12f)
            quadTo(cx, top - shellCrown, cx + outerHalf * .82f, top + shellCrown * .12f)
            quadTo(cx + outerHalf, top + shellCrown * .2f, cx + outerHalf, top + shellCrown)
            lineTo(cx + innerHalf, bottom)
            lineTo(cx - innerHalf, bottom)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.setShadowLayer(5f * scale, 0f, 3f * scale, Color.BLACK)
        paint.shader = LinearGradient(cx, top, cx, bottom,
            intArrayOf(Color.rgb(170, 175, 175), Color.rgb(92, 98, 100), Color.rgb(31, 35, 37)),
            null, Shader.TileMode.CLAMP)
        c.drawPath(shell, paint)
        paint.clearShadowLayer(); paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.4f * scale
        paint.color = Color.rgb(177, 182, 182)
        c.drawPath(shell, paint)

        // One continuous recessed cavity, matching the mockup's instrument-window shape.
        val values = arrayOf(readout.hours, readout.minutes, readout.seconds)
        val labels = arrayOf("HRS", "MINS", "SECS")
        val cavity = DiscClockVisualPolicy.readoutCavity(r)
        val cavityPath = Path().apply {
            moveTo(cx - cavity.topHalfWidth, cy + cavity.top + cavity.crownRise)
            quadTo(cx - cavity.topHalfWidth, cy + cavity.top + cavity.crownRise * .18f,
                cx - cavity.topHalfWidth * .80f, cy + cavity.top + cavity.crownRise * .12f)
            quadTo(cx, cy + cavity.top - cavity.crownRise,
                cx + cavity.topHalfWidth * .80f, cy + cavity.top + cavity.crownRise * .12f)
            quadTo(cx + cavity.topHalfWidth, cy + cavity.top + cavity.crownRise * .18f,
                cx + cavity.topHalfWidth, cy + cavity.top + cavity.crownRise)
            lineTo(cx + cavity.bottomHalfWidth, cy + cavity.bottom)
            lineTo(cx - cavity.bottomHalfWidth, cy + cavity.bottom)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.setShadowLayer(3.5f * scale, 0f, 2f * scale, Color.BLACK)
        paint.shader = LinearGradient(cx, cy + cavity.top, cx, cy + cavity.bottom,
            intArrayOf(Color.rgb(1, 2, 3), Color.rgb(15, 18, 19), Color.rgb(3, 4, 5)),
            null, Shader.TileMode.CLAMP)
        c.drawPath(cavityPath, paint)
        paint.clearShadowLayer(); paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 1.5f * scale
        paint.color = Color.rgb(61, 67, 69)
        c.drawPath(cavityPath, paint)
        paint.strokeWidth = .65f * scale
        paint.color = Color.rgb(220, 223, 222)
        val crownHighlight = Path().apply {
            moveTo(cx - cavity.topHalfWidth + 3f * scale, cy + cavity.top + cavity.crownRise)
            quadTo(cx, cy + cavity.top - cavity.crownRise + 1f * scale,
                cx + cavity.topHalfWidth - 3f * scale, cy + cavity.top + cavity.crownRise)
        }
        c.drawPath(crownHighlight, paint)

        cavity.separatorY.forEach { separator ->
            val half = cavity.halfWidthAt(separator) - 2.5f * scale
            paint.strokeWidth = .7f * scale
            paint.color = Color.rgb(79, 85, 87)
            c.drawLine(cx - half, cy + separator, cx + half, cy + separator, paint)
            paint.strokeWidth = .35f * scale
            paint.color = Color.rgb(185, 190, 190)
            c.drawLine(cx - half, cy + separator + .8f * scale, cx + half, cy + separator + .8f * scale, paint)
        }

        for (i in 0..2) {
            val centerY = cy + cavity.readoutCenterY[i]
            textPaint.textSize = 13f * scale
            textPaint.color = Color.rgb(234, 238, 237)
            c.drawText(values[i], cx, centerY - 1.5f * scale, textPaint)
            textPaint.textSize = 5.2f * scale
            textPaint.color = Color.rgb(179, 184, 184)
            c.drawText(labels[i], cx, centerY + 7.2f * scale, textPaint)
        }
        paint.strokeJoin = Paint.Join.MITER
    }
}
