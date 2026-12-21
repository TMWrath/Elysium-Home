package com.tmwrath.elysiumhome

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** A three-dial black-chrome clock whose time is expressed by physical illuminated spheres. */
class ElysiumSphereClockView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val layerPaint = Paint()
    private val calendar = Calendar.getInstance()
    private val boundsRect = RectF()
    private var previewTime: IntArray? = null

    // Shared-motion state: every clock widget advances on the same wall-clock second
    // boundary. The lit bearings glide around their races between sockets, and the
    // newest second lamp warms up over the glide instead of snapping on (ElysiumClockMotion).
    private var displayHourAngle = 0f
    private var displayMinuteAngle = 0f
    private var displaySecondEdge = 0f
    private var fromHourAngle = 0f
    private var fromMinuteAngle = 0f
    private var fromSecondEdge = 0f
    private var toHourAngle = 0f
    private var toMinuteAngle = 0f
    private var toSecondEdge = 0f
    private var animStartElapsed = 0L
    private var lastTickSecond = -1L
    private var lastPeriod = ""

    init {
        // Keep the procedural instrument at the display's native resolution. A software layer
        // caches this very detailed view into a texture and makes the 60-sphere tracks look soft.
        setLayerType(LAYER_TYPE_HARDWARE, null)
        isClickable = false
    }

    fun setPreviewTime(hour24: Int, minute: Int, second: Int) {
        previewTime = intArrayOf(hour24, minute, second)
        invalidate()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); postInvalidateOnAnimation() }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow && previewTime == null) postInvalidateOnAnimation()
    }

    /** Socket position of ball [index] on a dial with [count] sockets, in degrees. */
    private fun socketAngle(index: Int, count: Int): Float = index * 360f / count - 90f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        var gliding = false
        var period = lastPeriod
        val preview = previewTime
        if (preview != null) {
            val state = ElysiumSphereClockMechanism.state(preview[0], preview[1], preview[2])
            displayHourAngle = socketAngle(state.activeHourBall, 12)
            displayMinuteAngle = socketAngle(state.activeMinuteBall, 60)
            displaySecondEdge = state.illuminatedSecondBalls.toFloat()
            period = state.period
        } else {
            val nowWall = System.currentTimeMillis()
            val tick = nowWall / ElysiumClockMotion.TICK_MS
            calendar.timeInMillis = nowWall
            if (tick != lastTickSecond) {
                val state = ElysiumSphereClockMechanism.state(
                    calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), calendar.get(Calendar.SECOND))
                val targetHour = socketAngle(state.activeHourBall, 12)
                val targetMinute = socketAngle(state.activeMinuteBall, 60)
                val targetEdge = state.illuminatedSecondBalls.toFloat()
                if (lastTickSecond < 0) {
                    // First appearance settles instantly; later updates glide from where we are.
                    fromHourAngle = targetHour; toHourAngle = targetHour
                    fromMinuteAngle = targetMinute; toMinuteAngle = targetMinute
                    fromSecondEdge = targetEdge; toSecondEdge = targetEdge
                } else {
                    fromHourAngle = displayHourAngle
                    fromMinuteAngle = displayMinuteAngle
                    // At the top of the minute the ring discharges and the first lamp warms back in.
                    fromSecondEdge = if (targetEdge < displaySecondEdge) 0f else displaySecondEdge
                    toHourAngle = targetHour
                    toMinuteAngle = targetMinute
                    toSecondEdge = targetEdge
                }
                animStartElapsed = SystemClock.elapsedRealtime()
                lastTickSecond = tick
                period = state.period
            }
            lastPeriod = period
            val fraction = ElysiumClockMotion.glideFraction(animStartElapsed, SystemClock.elapsedRealtime())
            displayHourAngle = ElysiumClockMotion.glideDegrees(fromHourAngle, toHourAngle, fraction)
            displayMinuteAngle = ElysiumClockMotion.glideDegrees(fromMinuteAngle, toMinuteAngle, fraction)
            displaySecondEdge = ElysiumClockMotion.glideValue(fromSecondEdge, toSecondEdge, fraction)
            gliding = fraction < 1f
        }
        val scale = min(width / 380f, height / 330f)
        val cx = width / 2f
        val topCy = height * .275f
        val lowerCy = height * .695f
        val topR = min(width * .238f, height * .245f)
        val lowerR = min(width * .230f, height * .218f)

        drawDepthShadow(canvas, cx, topCy, topR, scale)
        val lowerSpacing = lowerR * 1.02f
        drawDepthShadow(canvas, cx - lowerSpacing, lowerCy, lowerR, scale)
        drawDepthShadow(canvas, cx + lowerSpacing, lowerCy, lowerR, scale)
        drawInstrumentChassis(canvas, cx, topCy, topR, lowerCy, lowerR, lowerSpacing, scale)
        drawHousing(canvas, cx, topCy, topR, scale)
        drawHousing(canvas, cx - lowerSpacing, lowerCy, lowerR, scale)
        drawHousing(canvas, cx + lowerSpacing, lowerCy, lowerR, scale)
        drawSphereDial(canvas, cx, topCy, topR, 12, displayHourAngle, 0f, true, scale)
        drawHourNumbers(canvas, cx, topCy, topR, scale)
        drawSphereDial(canvas, cx - lowerSpacing, lowerCy, lowerR, 60, displayMinuteAngle, 0f, false, scale)
        drawSphereDial(canvas, cx + lowerSpacing, lowerCy, lowerR, 60, Float.NaN, displaySecondEdge, false, scale)
        drawCenter(canvas, cx, topCy, topR, scale)
        drawCenter(canvas, cx - lowerSpacing, lowerCy, lowerR, scale)
        drawCenter(canvas, cx + lowerSpacing, lowerCy, lowerR, scale)
        drawPeriod(canvas, cx + topR * 1.17f, topCy + topR * .08f, period, scale)

        if (previewTime == null) {
            ElysiumClockMotion.scheduleNext(this, gliding, System.currentTimeMillis())
        }
    }

    private fun drawDepthShadow(c: Canvas, cx: Float, cy: Float, r: Float, scale: Float) {
        // Soft cast shadow, then a visible stack of dark sidewall slices. The offset establishes
        // an upper-left light source and gives the face actual thickness against any wallpaper.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx + r * .05f, cy + r * .08f, r * 1.12f,
            intArrayOf(Color.argb(185, 0, 0, 0), Color.argb(95, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0f, .70f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx + r * .05f, cy + r * .09f, r * 1.07f, paint)
        paint.shader = null
        val depth = (10f * scale).coerceAtLeast(4f)
        var slice = depth.toInt()
        while (slice >= 1) {
            val f = slice / depth
            paint.color = Color.rgb((5 + 20 * (1f - f)).toInt(), (7 + 22 * (1f - f)).toInt(), (8 + 24 * (1f - f)).toInt())
            c.drawCircle(cx + slice * .58f, cy + slice.toFloat(), r, paint)
            slice--
        }
        // Bright edge catching the light on the raised rear lip.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f * scale
        paint.color = Color.rgb(205, 214, 216)
        boundsRect.set(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(boundsRect, 204f, 118f, false, paint)
    }

    private fun drawHousing(c: Canvas, cx: Float, cy: Float, r: Float, scale: Float) {
        // Broad, quiet satin-black face. Depth comes from silhouette and narrow functional
        // bevels—not from covering the entire plate in decorative chrome rings.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx - r * .34f, cy - r * .39f, r * 1.48f,
            intArrayOf(Color.rgb(43, 48, 50), Color.rgb(17, 21, 22), Color.rgb(5, 7, 8), Color.rgb(15, 18, 19), Color.rgb(1, 2, 3)),
            floatArrayOf(0f, .20f, .57f, .82f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // Only the outer casing lip and the bearing race remain polished.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f * scale
        paint.shader = chromeGradient(cx, cy, r)
        c.drawCircle(cx, cy, r * .975f, paint)
        paint.shader = null
        paint.strokeWidth = 5.5f * scale
        paint.color = Color.rgb(0, 1, 2)
        c.drawCircle(cx, cy, r * .735f, paint)
        paint.strokeWidth = 1.15f * scale
        paint.color = Color.argb(145, 174, 184, 187)
        c.drawArc(RectF(cx-r*.735f, cy-r*.735f, cx+r*.735f, cy+r*.735f), 198f, 116f, false, paint)
        paint.color = Color.argb(210, 0, 0, 0)
        c.drawArc(RectF(cx-r*.735f, cy-r*.735f, cx+r*.735f, cy+r*.735f), 18f, 150f, false, paint)

        // Four restrained fasteners are enough to establish mechanical construction.
        for (i in 0 until 4) {
            val a = Math.toRadians(i * 90.0 + 45.0)
            drawChromeSphere(c, cx + cos(a).toFloat() * r * .90f, cy + sin(a).toFloat() * r * .90f, r * .025f, scale)
        }
        // Directional bevels: brilliant upper-left edge, nearly black lower-right falloff.
        boundsRect.set(cx - r * .965f, cy - r * .965f, cx + r * .965f, cy + r * .965f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.15f * scale
        paint.shader = null
        paint.color = Color.argb(205, 218, 226, 228)
        c.drawArc(boundsRect, 198f, 116f, false, paint)
        paint.strokeWidth = 3.8f * scale
        paint.color = Color.argb(225, 0, 0, 0)
        c.drawArc(boundsRect, 18f, 150f, false, paint)
    }

    private fun chromeGradient(cx: Float, cy: Float, r: Float): Shader = LinearGradient(
        cx - r, cy - r, cx + r, cy + r,
        intArrayOf(Color.rgb(28, 33, 35), Color.WHITE, Color.rgb(75, 84, 87), Color.rgb(8, 11, 12), Color.rgb(220, 228, 230), Color.rgb(25, 30, 32)),
        floatArrayOf(0f, .16f, .31f, .54f, .78f, 1f), Shader.TileMode.CLAMP
    )

    private fun drawInstrumentChassis(
        c: Canvas,
        cx: Float,
        topCy: Float,
        topR: Float,
        lowerCy: Float,
        lowerR: Float,
        lowerSpacing: Float,
        scale: Float
    ) {
        // Fine chassis rails from the mockup: dark structural members with only a hairline of
        // reflected silver. They sit behind the housings and terminate in a machined junction.
        val leftX = cx - lowerSpacing
        val rightX = cx + lowerSpacing
        val rails = arrayOf(
            Path().apply {
                moveTo(cx - topR * .72f, topCy + topR * .48f)
                cubicTo(
                    cx - topR * 1.00f, topCy + topR * .78f,
                    leftX + lowerR * .90f, lowerCy - lowerR * 1.03f,
                    leftX + lowerR * .34f, lowerCy - lowerR * .82f
                )
            },
            Path().apply {
                moveTo(cx + topR * .72f, topCy + topR * .48f)
                cubicTo(
                    cx + topR * 1.00f, topCy + topR * .78f,
                    rightX - lowerR * .90f, lowerCy - lowerR * 1.03f,
                    rightX - lowerR * .34f, lowerCy - lowerR * .82f
                )
            },
            Path().apply {
                moveTo(leftX + lowerR * .78f, lowerCy + lowerR * .60f)
                cubicTo(
                    cx - lowerR * .42f, lowerCy + lowerR * .72f,
                    cx + lowerR * .42f, lowerCy + lowerR * .72f,
                    rightX - lowerR * .78f, lowerCy + lowerR * .60f
                )
            }
        )
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        rails.forEach { rail ->
            paint.shader = null
            paint.strokeWidth = 6.2f * scale
            paint.color = Color.argb(240, 1, 3, 4)
            c.drawPath(rail, paint)
            paint.strokeWidth = 1.05f * scale
            paint.shader = LinearGradient(cx - topR, topCy, cx + topR, lowerCy,
                intArrayOf(Color.rgb(62, 70, 72), Color.rgb(203, 211, 213), Color.rgb(34, 40, 42)),
                null, Shader.TileMode.CLAMP)
            c.save()
            c.translate(-.8f * scale, -.8f * scale)
            c.drawPath(rail, paint)
            c.restore()
        }
        paint.shader = null
        paint.strokeCap = Paint.Cap.BUTT

        val junctionY = lowerCy - lowerR * .88f
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx - 2f * scale, junctionY - 2f * scale, 9f * scale,
            intArrayOf(Color.WHITE, Color.rgb(85, 95, 98), Color.rgb(4, 6, 7), Color.BLACK),
            null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, junctionY, 7f * scale, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .8f * scale
        paint.color = Color.argb(190, 210, 218, 220)
        c.drawCircle(cx, junctionY, 7f * scale, paint)
    }

    private fun drawSphereDial(c: Canvas, cx: Float, cy: Float, r: Float, count: Int, activeAngleDeg: Float, edgeBalls: Float, hourDial: Boolean, scale: Float) {
        val orbit = r * .66f
        val ballR = if (hourDial) r * .092f else r * .034f

        // A real race beneath the sockets: recessed channel, polished inner lip, and sparse
        // radial mounting ties. This remains visible in the gaps between individual bearings.
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.strokeWidth = (ballR * 1.55f).coerceAtLeast(3f * scale)
        paint.color = Color.rgb(0, 2, 3)
        c.drawCircle(cx, cy, orbit, paint)
        paint.strokeWidth = (ballR * .20f).coerceAtLeast(.65f * scale)
        paint.color = Color.argb(160, 154, 166, 169)
        c.drawCircle(cx, cy, orbit - ballR * .82f, paint)
        paint.color = Color.argb(210, 0, 0, 0)
        c.drawCircle(cx, cy, orbit + ballR * .84f, paint)
        val tieStep = if (hourDial) 1 else 5
        for (i in 0 until count step tieStep) {
            val a = Math.toRadians(i * 360.0 / count - 90.0)
            paint.strokeWidth = .7f * scale
            paint.color = Color.argb(115, 151, 163, 166)
            c.drawLine(
                cx + cos(a).toFloat() * (orbit - ballR * 1.55f),
                cy + sin(a).toFloat() * (orbit - ballR * 1.55f),
                cx + cos(a).toFloat() * (orbit + ballR * 1.55f),
                cy + sin(a).toFloat() * (orbit + ballR * 1.55f),
                paint
            )
        }

        for (i in 0 until count) {
            val angle = Math.toRadians(i * 360.0 / count - 90.0)
            val x = cx + cos(angle).toFloat() * orbit
            val y = cy + sin(angle).toFloat() * orbit
            // Progress fills light whole bearings; the newest lamp warms up through the glide.
            val intensity = if (edgeBalls > 0f) (edgeBalls - i).coerceIn(0f, 1f) else 0f
            drawBearingSocket(c, x, y, ballR, scale)
            when {
                intensity >= 1f -> drawLitSphere(c, x, y, ballR, scale, hourDial)
                intensity > 0f -> drawLitSphere(c, x, y, ballR, scale, hourDial, intensity)
                else -> drawChromeSphere(c, x, y, ballR, scale)
            }
        }

        // The active bearing is a single lit sphere that glides around the race between
        // sockets rather than teleporting; at rest it parks exactly on its socket.
        if (!activeAngleDeg.isNaN()) {
            val a = Math.toRadians(activeAngleDeg.toDouble())
            val x = cx + cos(a).toFloat() * orbit
            val y = cy + sin(a).toFloat() * orbit
            drawBearingSocket(c, x, y, ballR, scale)
            drawLitSphere(c, x, y, ballR, scale, hourDial)
        }
    }

    private fun drawBearingSocket(c: Canvas, x: Float, y: Float, r: Float, scale: Float) {
        // A bearing only reads as a solid object when the eye can see what it is seated in.
        // The offset black cavity, machined retaining ring and lower contact crescent establish
        // separation between the orb and dial instead of leaving it as a painted dot.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(x + r * .18f, y + r * .28f, r * 1.48f,
            intArrayOf(Color.BLACK, Color.rgb(1, 2, 3), Color.rgb(43, 49, 51), Color.rgb(7, 9, 10)),
            floatArrayOf(0f, .58f, .76f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x + r * .10f, y + r * .16f, r * 1.38f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (r * .16f).coerceAtLeast(.7f * scale)
        paint.color = Color.argb(210, 139, 151, 154)
        c.drawArc(RectF(x-r*1.28f, y-r*1.28f, x+r*1.28f, y+r*1.28f), 198f, 112f, false, paint)
        paint.color = Color.argb(245, 0, 0, 0)
        c.drawArc(RectF(x-r*1.28f, y-r*1.28f, x+r*1.28f, y+r*1.28f), 18f, 150f, false, paint)
    }

    private fun drawChromeSphere(c: Canvas, x: Float, y: Float, r: Float, scale: Float) {
        // Lower cast/contact shadow belongs to the sphere, not the face behind it.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(x + r * .24f, y + r * .52f, r * 1.25f,
            intArrayOf(Color.argb(235, 0, 0, 0), Color.argb(145, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP)
        c.drawOval(RectF(x-r*1.13f, y-r*.35f, x+r*1.30f, y+r*1.42f), paint)
        // Main bearing: an off-centre multi-band reflection. The silver underside is reflected
        // dial light; the near-black equator gives the globe its round volume.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(x - r * .30f, y - r * .38f, r * 1.36f,
            intArrayOf(Color.WHITE, Color.rgb(224, 231, 232), Color.rgb(111, 122, 125),
                Color.rgb(17, 22, 24), Color.rgb(0, 1, 2), Color.rgb(92, 103, 106), Color.rgb(205, 214, 216)),
            floatArrayOf(0f, .10f, .24f, .47f, .68f, .87f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, paint)
        paint.shader = null
        // Curved horizon reflections wrap around the surface instead of outlining a flat disc.
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = (r * .12f).coerceAtLeast(.55f * scale)
        paint.color = Color.argb(205, 245, 249, 249)
        c.drawArc(RectF(x-r*.78f, y-r*.72f, x+r*.68f, y+r*.43f), 202f, 102f, false, paint)
        paint.strokeWidth = (r * .09f).coerceAtLeast(.45f * scale)
        paint.color = Color.argb(145, 196, 207, 210)
        c.drawArc(RectF(x-r*.72f, y-r*.12f, x+r*.80f, y+r*.82f), 28f, 118f, false, paint)
        paint.strokeCap = Paint.Cap.BUTT
        // Edge lighting is directional, never a complete outline.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (r * .10f).coerceAtLeast(.55f * scale)
        paint.color = Color.argb(230, 235, 241, 242)
        c.drawArc(RectF(x-r*.94f, y-r*.94f, x+r*.94f, y+r*.94f), 190f, 126f, false, paint)
        paint.color = Color.argb(220, 0, 0, 0)
        c.drawArc(RectF(x-r*.94f, y-r*.94f, x+r*.94f, y+r*.94f), 12f, 158f, false, paint)
        // Primary and secondary pin highlights.
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(235, 255, 255, 255)
        c.drawOval(RectF(x-r*.50f, y-r*.57f, x-r*.16f, y-r*.29f), paint)
        paint.color = Color.argb(155, 255, 255, 255)
        c.drawCircle(x + r * .28f, y - r * .25f, (r * .075f).coerceAtLeast(.35f), paint)
    }

    private fun drawLitSphere(c: Canvas, x: Float, y: Float, r: Float, scale: Float, flip: Boolean, intensity: Float = 1f) {
        // A lamp warming up reads as chrome first, then the lit glass fades in over it.
        if (intensity <= .01f) {
            drawChromeSphere(c, x, y, r, scale)
            return
        }
        if (intensity >= .999f) {
            drawLitSphereBody(c, x, y, r, scale, flip)
            return
        }
        drawChromeSphere(c, x, y, r, scale)
        layerPaint.alpha = (intensity * 255f).toInt()
        val saveCount = c.saveLayer(x - r * 1.9f, y - r * 1.9f, x + r * 1.9f, y + r * 1.9f, layerPaint)
        drawLitSphereBody(c, x, y, r, scale, flip)
        c.restoreToCount(saveCount)
    }

    private fun drawLitSphereBody(c: Canvas, x: Float, y: Float, r: Float, scale: Float, flip: Boolean) {
        // The active marker remains a round bearing, but reads as warm glass over a lamp.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(x, y, r * 1.75f,
            intArrayOf(Color.argb(150, 255, 226, 128), Color.argb(65, 255, 188, 48), Color.TRANSPARENT),
            floatArrayOf(0f, .48f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 1.72f, paint)
        paint.shader = RadialGradient(x - r * .28f, y - r * .34f, r * 1.30f,
            intArrayOf(Color.WHITE, Color.rgb(241, 244, 239), Color.rgb(176, 181, 172),
                Color.rgb(62, 57, 42), Color.rgb(7, 9, 9), Color.rgb(155, 164, 160)),
            floatArrayOf(0f, .12f, .30f, .55f, .78f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, paint)
        // The lamp is contained inside the glass/steel bearing instead of recoloring its shell.
        paint.shader = RadialGradient(x - r * .12f, y - r * .10f, r * .64f,
            intArrayOf(Color.WHITE, Color.rgb(255, 242, 190), Color.argb(215, 255, 178, 47), Color.TRANSPARENT),
            floatArrayOf(0f, .20f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * .66f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = (r * .11f).coerceAtLeast(.55f * scale)
        paint.color = Color.argb(235, 255, 255, 247)
        c.drawArc(RectF(x-r*.90f, y-r*.90f, x+r*.90f, y+r*.90f), 194f, 118f, false, paint)
        paint.color = Color.argb(210, 77, 37, 3)
        c.drawArc(RectF(x-r*.92f, y-r*.92f, x+r*.92f, y+r*.92f), 15f, 160f, false, paint)
        paint.strokeWidth = (r * .10f).coerceAtLeast(.45f * scale)
        paint.color = Color.argb(175, 255, 250, 219)
        c.drawArc(RectF(x-r*.72f, y-r*.70f, x+r*.68f, y+r*.40f), 205f, 96f, false, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        c.drawOval(RectF(x-r*.48f, y-r*.57f, x-r*.16f, y-r*.30f), paint)
    }

    private fun drawCenter(c: Canvas, cx: Float, cy: Float, r: Float, scale: Float) {
        // Every layer shares the exact housing axis. The reference is sculptural, not digital.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx, cy, r * .41f,
            intArrayOf(Color.BLACK, Color.rgb(3, 4, 5), Color.rgb(72, 81, 84)),
            floatArrayOf(0f, .73f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * .385f, paint)
        paint.shader = RadialGradient(cx - r * .08f, cy - r * .10f, r * .35f,
            intArrayOf(Color.rgb(57, 64, 66), Color.rgb(14, 18, 19), Color.rgb(2, 4, 5)),
            null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * .325f, paint)
        paint.shader = null

        // Concentric crosshair cage, centered precisely on the housing.
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 1f * scale
        paint.color = Color.argb(130, 161, 172, 175)
        c.drawLine(cx - r * .29f, cy, cx + r * .29f, cy, paint)
        c.drawLine(cx, cy - r * .29f, cx, cy + r * .29f, paint)
        paint.strokeWidth = .7f * scale
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            paint.color = if (i % 2 == 0) Color.argb(100, 180, 190, 192) else Color.argb(150, 0, 0, 0)
            c.drawLine(
                cx + cos(a).toFloat() * r * .19f, cy + sin(a).toFloat() * r * .19f,
                cx + cos(a).toFloat() * r * .345f, cy + sin(a).toFloat() * r * .345f,
                paint
            )
        }
        paint.strokeWidth = 1.1f * scale
        paint.color = Color.argb(135, 158, 169, 172)
        c.drawCircle(cx, cy, r * .278f, paint)
        paint.strokeWidth = 2f * scale
        paint.color = Color.argb(195, 0, 0, 0)
        c.drawCircle(cx, cy, r * .337f, paint)
        paint.strokeWidth = 1.3f * scale
        paint.color = Color.rgb(112, 121, 124)
        c.drawCircle(cx, cy, r * .325f, paint)

        // Nested lens stack: alternating recessed races and polished retaining lips.
        val lensRings = arrayOf(
            .245f to Color.argb(205, 5, 7, 8),
            .222f to Color.argb(165, 190, 201, 203),
            .205f to Color.argb(230, 0, 0, 0),
            .187f to Color.argb(145, 112, 124, 127)
        )
        lensRings.forEachIndexed { index, ring ->
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (if (index % 2 == 0) 2.4f else .85f) * scale
            paint.color = ring.second
            c.drawCircle(cx, cy, r * ring.first, paint)
        }
        // Four tiny cage pivots lock the aligned crosshair to the inner retaining plate.
        for (i in 0 until 4) {
            val a = Math.toRadians(i * 90.0)
            drawChromeSphere(c,
                cx + cos(a).toFloat() * r * .255f,
                cy + sin(a).toFloat() * r * .255f,
                r * .018f,
                scale
            )
        }

        // Glass-and-metal central dome replaces the digital value and label.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx - r * .055f, cy - r * .07f, r * .19f,
            intArrayOf(Color.WHITE, Color.rgb(117, 130, 133), Color.rgb(17, 22, 24), Color.BLACK, Color.rgb(71, 81, 84)),
            floatArrayOf(0f, .11f, .40f, .76f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * .17f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .9f * scale
        paint.color = Color.argb(205, 212, 221, 223)
        boundsRect.set(cx-r*.158f, cy-r*.158f, cx+r*.158f, cy+r*.158f)
        c.drawArc(boundsRect, 195f, 118f, false, paint)
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawHourNumbers(c: Canvas, cx: Float, cy: Float, r: Float, scale: Float) {
        textPaint.textSize = r * .071f
        textPaint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        for (hour in 1..12) {
            val angle = Math.toRadians(hour * 30.0 - 90.0)
            // Move numerals into their own outer annulus, leaving air around every bearing.
            val x = cx + cos(angle).toFloat() * r * .845f
            val y = cy + sin(angle).toFloat() * r * .845f - (textPaint.ascent() + textPaint.descent()) / 2f
            // Three-pass embossed metal lettering, lit from the same upper-left direction.
            textPaint.color = Color.rgb(0, 0, 0)
            c.drawText(hour.toString(), x + 1.6f * scale, y + 2.0f * scale, textPaint)
            textPaint.color = Color.rgb(229, 235, 236)
            c.drawText(hour.toString(), x - .65f * scale, y - .8f * scale, textPaint)
            textPaint.color = Color.rgb(105, 115, 118)
            c.drawText(hour.toString(), x, y, textPaint)
        }
        textPaint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private fun drawPeriod(c: Canvas, cx: Float, y: Float, period: String, scale: Float) {
        // Independent vertical indicator module, rather than labels floating inside the dial.
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx - 3f * scale, y - 5f * scale, 23f * scale,
            intArrayOf(Color.rgb(49, 55, 57), Color.rgb(8, 11, 12), Color.BLACK), null, Shader.TileMode.CLAMP)
        boundsRect.set(cx - 15f * scale, y - 31f * scale, cx + 15f * scale, y + 32f * scale)
        c.drawRoundRect(boundsRect, 12f * scale, 12f * scale, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .8f * scale
        paint.color = Color.argb(170, 164, 175, 178)
        c.drawRoundRect(boundsRect, 12f * scale, 12f * scale, paint)
        val labels = arrayOf("AM", "PM")
        labels.forEachIndexed { i, label ->
            val lampY = y + (i * 28f - 14f) * scale
            val active = label == period
            paint.style = Paint.Style.FILL
            paint.shader = if (active) {
                RadialGradient(cx - 2f * scale, lampY - 2f * scale, 8f * scale,
                    intArrayOf(Color.WHITE, Color.rgb(255, 232, 156), Color.rgb(177, 94, 13), Color.rgb(18, 12, 5)),
                    null, Shader.TileMode.CLAMP)
            } else {
                RadialGradient(cx - 2f * scale, lampY - 2f * scale, 8f * scale,
                    intArrayOf(Color.rgb(151, 161, 163), Color.rgb(39, 46, 48), Color.rgb(2, 4, 5)),
                    null, Shader.TileMode.CLAMP)
            }
            if (active) paint.setShadowLayer(6f * scale, 0f, 0f, Color.rgb(255, 183, 47))
            c.drawCircle(cx, lampY, 6.2f * scale, paint)
            paint.shader = null
            paint.clearShadowLayer()
            textPaint.textSize = 5f * scale
            textPaint.color = if (active) Color.rgb(236, 224, 190) else Color.rgb(102, 112, 115)
            c.drawText(label, cx, lampY + 10f * scale, textPaint)
        }
    }
}
