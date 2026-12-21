package com.tmwrath.elysiumhome

data class DiscReadoutCavity(
    val top: Float,
    val bottom: Float,
    val topHalfWidth: Float,
    val bottomHalfWidth: Float,
    val crownRise: Float,
    val separatorY: List<Float>,
    val readoutCenterY: List<Float>
) {
    fun halfWidthAt(y: Float): Float {
        val progress = ((y - top) / (bottom - top)).coerceIn(0f, 1f)
        return topHalfWidth + (bottomHalfWidth - topHalfWidth) * progress
    }
}

data class CenterHubLayout(
    val fastenerCenters: List<Pair<Float, Float>>,
    val upperDatum: Pair<Float, Float>,
    val lowerDatum: Pair<Float, Float>,
    val wordmarkWidthFraction: Float
)

object DiscClockVisualPolicy {
    /** Keeps the case and its software shadow comfortably inside the host widget bounds. */
    const val faceDiameterFraction = .88f
    const val centerYOffsetFraction = -.01f

    /** Labels are painted into the rotated canvas without compensating for the disc pose. */
    fun labelCounterRotationDegrees(discRotationDegrees: Float): Float = 0f

    /** Engraved dial text follows the local tangent; the parent dial supplies all live rotation. */
    fun labelOrientationOnDial(labelAngleDegrees: Float): Float = labelAngleDegrees + 90f

    fun labelAngleForTick(tickAngleDegrees: Float): Float = tickAngleDegrees

    fun majorTickStartRadius(outer: Float, inner: Float): Float =
        outer * .955f - (outer - inner) * .23f

    fun labelRadius(outer: Float, inner: Float): Float = inner + (outer - inner) * .28f

    fun centerHubLayout(radius: Float) = CenterHubLayout(
        fastenerCenters = listOf(-.48f * radius to .42f * radius, .48f * radius to .42f * radius),
        upperDatum = -.78f * radius to -.35f * radius,
        lowerDatum = .35f * radius to .78f * radius,
        wordmarkWidthFraction = .72f
    )

    /** One long tapered instrument cavity, with separators rather than independent cards. */
    fun readoutCavity(radius: Float) = DiscReadoutCavity(
        top = -.975f * radius,
        bottom = -.235f * radius,
        topHalfWidth = .225f * radius,
        bottomHalfWidth = .115f * radius,
        crownRise = .016f * radius,
        separatorY = listOf(-.715f * radius, -.475f * radius),
        readoutCenterY = listOf(-.845f * radius, -.595f * radius, -.355f * radius)
    )
}
