package com.tmwrath.elysiumhome

import kotlin.math.abs

/** Android-free interaction and empty-state policy for Simple Mode's top carousel. */
object SimpleTopCarouselPolicy {
    const val CLOCK_PAGE = 0
    const val MEDIA_PAGE = 1
    private const val SWIPE_WIDTH_FRACTION = 0.08f

    fun homePage(): Int = CLOCK_PAGE

    /** Active-session polling is only useful while the media page is visible. */
    fun shouldPollMedia(currentPage: Int): Boolean = currentPage == MEDIA_PAGE

    fun isHorizontalSwipe(deltaX: Float, deltaY: Float, widthPx: Float): Boolean =
        widthPx > 0f && abs(deltaX) >= widthPx * SWIPE_WIDTH_FRACTION && abs(deltaX) > abs(deltaY)

    fun pageAfterSwipe(currentPage: Int, deltaX: Float, widthPx: Float, deltaY: Float = 0f): Int {
        if (!isHorizontalSwipe(deltaX, deltaY, widthPx)) return currentPage
        return when {
            deltaX < 0f && currentPage == CLOCK_PAGE -> MEDIA_PAGE
            deltaX > 0f && currentPage == MEDIA_PAGE -> CLOCK_PAGE
            else -> currentPage
        }
    }

    fun primaryText(title: String?, appLabel: String?): String = when {
        title == null && appLabel == null -> "Nothing playing"
        title.isNullOrBlank() -> "Unknown track"
        else -> title
    }

    fun seekPositionMs(progress: Int, max: Int, durationMs: Long): Long {
        if (max <= 0 || durationMs <= 0L) return 0L
        return (progress.coerceIn(0, max).toLong() * durationMs) / max.toLong()
    }

    fun remainingTimeText(positionMs: Long, durationMs: Long): String {
        if (durationMs <= 0L) return ""
        val totalSeconds = ((durationMs - positionMs).coerceAtLeast(0L)) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) "-%d:%02d:%02d".format(hours, minutes, seconds)
        else "-%d:%02d".format(minutes, seconds)
    }

    /** A media card tap may only try to launch a real source package; never guess one. */
    fun launchableSourcePackage(packageName: String?): Boolean = !packageName.isNullOrBlank()

    /** What a finished media-card touch gesture means for the card's owner. */
    enum class MediaCardGesture { TAP, HORIZONTAL_SWIPE, NONE }

    /**
     * Classifies media-card movement so the card can share its gesture stream: horizontal swipes
     * belong to the carousel, sub-slop movement stays a click, anything else is ignored.
     */
    fun mediaCardGesture(deltaX: Float, deltaY: Float, widthPx: Float, touchSlopPx: Float): MediaCardGesture = when {
        isHorizontalSwipe(deltaX, deltaY, widthPx) -> MediaCardGesture.HORIZONTAL_SWIPE
        abs(deltaX) <= touchSlopPx && abs(deltaY) <= touchSlopPx -> MediaCardGesture.TAP
        else -> MediaCardGesture.NONE
    }
}
