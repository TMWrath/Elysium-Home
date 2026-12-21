package com.tmwrath.elysiumhome

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.exp

/**
 * Elysium's fluid alphabet scrubber. The touched letter blooms toward the content while its
 * neighbours follow a soft wave, then the rail settles back when released.
 */
class FlowingAlphabetScroller(
    context: Context,
    private val accentColor: () -> Int,
    private val availableLetters: () -> Set<Char>,
    private val onLetterSelected: (Char) -> Unit,
    private val onInteractionStart: () -> Unit = {},
    private val onInteractionEnd: () -> Unit = {},
) : View(context) {
    private fun letters(): List<Char> = availableLetters()
        .asSequence()
        .map(Char::uppercaseChar)
        .filter { it in 'A'..'Z' }
        .distinct()
        .sorted()
        .toList()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleBounds = RectF()
    private var touchY = 0f
    private var influence = 0f
    private var selectedIndex = -1
    private var settleAnimator: ValueAnimator? = null

    init {
        isClickable = true
        contentDescription = "Alphabet scroller"
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wantedWidth = (74f * resources.displayMetrics.density).toInt()
        setMeasuredDimension(resolveSize(wantedWidth, widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (height <= 0) return
        val letters = letters()
        if (letters.isEmpty()) return
        val density = resources.displayMetrics.density
        val top = 8f * density
        val bottom = height - 8f * density
        val step = (bottom - top) / letters.size
        val baseX = width - 14f * density
        val activeIndex = if (selectedIndex >= 0) selectedIndex else indexForY(touchY)

        letters.forEachIndexed { index, letter ->
            val centerY = top + step * (index + 0.5f)
            val distance = abs(index - activeIndex).toFloat()
            val wave = exp(-distance * distance / 4.5f) * influence
            val x = baseX - 29f * density * wave
            val scale = 1f + 0.48f * wave
            val active = index == activeIndex && influence > 0.02f

            if (active) {
                val radius = 17f * density * (0.72f + 0.28f * influence)
                bubbleBounds.set(x - radius, centerY - radius, x + radius, centerY + radius)
                bubblePaint.color = accentColor()
                bubblePaint.alpha = (235 * influence).toInt().coerceIn(0, 235)
                bubblePaint.setShadowLayer(10f * density, 0f, 2f * density, Color.argb(120, 0, 0, 0))
                canvas.drawOval(bubbleBounds, bubblePaint)
                bubblePaint.clearShadowLayer()
            }

            textPaint.textSize = 9.5f * density * scale
            textPaint.color = if (active) Color.BLACK else accentColor()
            textPaint.alpha = if (active) 255 else (185 + 70 * wave).toInt().coerceIn(0, 255)
            val baseline = centerY - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(letter.toString(), x, baseline, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!AlphabetRailTouchPolicy.acceptsDown(
                        event.x, width.toFloat(), resources.displayMetrics.density, alpha, letters().isNotEmpty()
                    )) return false
                selectedIndex = -1
                parent?.requestDisallowInterceptTouchEvent(true)
                settleAnimator?.cancel()
                influence = 1f
                onInteractionStart()
                updateSelection(event.y)
                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                updateSelection(event.y)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                settle()
                onInteractionEnd()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateSelection(y: Float) {
        val letters = letters()
        if (letters.isEmpty()) return
        touchY = y.coerceIn(0f, height.toFloat())
        val next = indexForY(touchY, letters.size)
        if (next != selectedIndex) {
            selectedIndex = next
            onLetterSelected(letters[next])
            if (influence > 0f) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
        invalidate()
    }

    private fun indexForY(y: Float, letterCount: Int = letters().size): Int {
        if (letterCount <= 0) return 0
        if (height <= 0) return 0
        val density = resources.displayMetrics.density
        val top = 8f * density
        val usable = (height - 16f * density).coerceAtLeast(1f)
        return (((y - top) / usable) * letterCount).toInt().coerceIn(0, letterCount - 1)
    }

    private fun settle() {
        settleAnimator?.cancel()
        settleAnimator = ValueAnimator.ofFloat(influence, 0f).apply {
            duration = 280L
            interpolator = DecelerateInterpolator(1.7f)
            addUpdateListener {
                influence = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }
}
