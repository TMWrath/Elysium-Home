package com.tmwrath.tmw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.widget.ImageView

/** Gallery only: demonstrate lock/unlock without changing the running wallpaper. */
internal class LiveGalleryImage(context: Context, accent: Int?, lava: Boolean = false) : ImageView(context) {
    private val lamp = if (lava) BeastLava(resources) else null
    private val aura = accent?.let { EdenAuraRenderer() }
    private val color = accent ?: EdenAuraContract.ACCENT
    private val blend = Paint(Paint.FILTER_BITMAP_FLAG)
    private var started = 0L
    private var visible = false
    var lockFrame: Bitmap? = null
        set(value) {
            field = value
            started = SystemClock.uptimeMillis()
            invalidate()
        }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        if (visible) {
            started = SystemClock.uptimeMillis()
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val elapsed = SystemClock.uptimeMillis() - started
        if (lamp != null) {
            lamp.draw(canvas,0,0,width,height,elapsed/1000f,color)
        } else if (aura != null) {
            val metrics = resources.displayMetrics
            val density = metrics.density * width / metrics.widthPixels.coerceAtLeast(1)
            aura.render(canvas, 0, 0, width, height,
                EdenAuraContract.STATIC_TIME_SECONDS + elapsed / 1000f, density, color)
        } else {
            val lock = lockFrame ?: return
            // Both source frames have identical bounds; reuse the home center-crop.
            blend.alpha = lockOpacity(elapsed)
            if (blend.alpha > 0) canvas.drawBitmap(lock, imageMatrix, blend)
        }
        if (visible && isAttachedToWindow) {
            if (lamp != null) postInvalidateOnAnimation() else postInvalidateDelayed(EdenAuraContract.FRAME_MS)
        }
    }
}

// Hold each state, then fade the light over half a second.
internal fun lockOpacity(elapsedMs: Long): Int {
    val phase = elapsedMs % 4000L
    return (minOf(phase - 1500L, 4000L - phase).coerceIn(0L, 500L) * 255 / 500).toInt()
}
