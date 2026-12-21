package com.tmwrath.elysiumhome

import android.view.View

/**
 * Shared motion spec for every Elysium clock widget.
 *
 * All clocks advance on the same wall-clock second boundaries and glide between
 * poses over the same duration and easing curve, so any two instruments on the
 * same screen move in visible unison — and no element ever snaps to a new
 * rotation. While a glide is running the view redraws frame-synced; once the
 * pose settles it sleeps until the next shared boundary.
 */
object ElysiumClockMotion {
    /** Every widget adopts a new pose on wall-clock second boundaries. */
    const val TICK_MS = 1000L

    /**
     * How long an advancing element takes to rotate/glide into its new pose.
     * Keep this brief: all custom clock views redraw every frame while gliding,
     * then sleep. A 700 ms window kept Home rendering for most of every second
     * and starved launcher input on widget-heavy pages.
     */
    const val GLIDE_MS = 250L

    /** Smooth deceleration: quick departure, gentle mechanical settle. */
    fun ease(fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        val inv = 1f - t
        return 1f - inv * inv * inv
    }

    /** Glide progress [0..1] for an animation started at [startElapsed], clamped. */
    fun glideFraction(startElapsed: Long, nowElapsed: Long): Float =
        if (GLIDE_MS <= 0L) 1f
        else ((nowElapsed - startElapsed).toFloat() / GLIDE_MS.toFloat()).coerceIn(0f, 1f)

    /**
     * Interpolates an angle from [from] toward [to] along the shortest rotational
     * path, wrapping safely at 360°, eased by [fraction]. Result is normalized
     * into [0, 360) so discs and markers spin through the wrap instead of ever
     * jumping the long way round.
     */
    fun glideDegrees(from: Float, to: Float, fraction: Float): Float {
        var delta = (to - from) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return normalizeDegrees(from + delta * ease(fraction))
    }

    /** Eased linear interpolation for progress fills that never wrap backwards. */
    fun glideValue(from: Float, to: Float, fraction: Float): Float = from + (to - from) * ease(fraction)

    /** Maps an angle into [0, 360). */
    fun normalizeDegrees(degrees: Float): Float {
        val wrapped = degrees % 360f
        return if (wrapped < 0f) wrapped + 360f else wrapped
    }

    /** Millis from [nowWall] until the next shared second boundary. */
    fun msUntilNextTick(nowWall: Long): Long = (TICK_MS - nowWall % TICK_MS).coerceIn(1L, TICK_MS)

    /**
     * Draw scheduling shared by all clock widgets: frame-synced while gliding,
     * asleep until the next boundary otherwise.
     */
    fun scheduleNext(view: View, gliding: Boolean, nowWall: Long) {
        if (!view.isAttachedToWindow || view.visibility != View.VISIBLE) return
        if (gliding) view.postInvalidateOnAnimation() else view.postInvalidateDelayed(msUntilNextTick(nowWall))
    }
}
