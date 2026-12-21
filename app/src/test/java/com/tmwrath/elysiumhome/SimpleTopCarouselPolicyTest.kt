package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleTopCarouselPolicyTest {
    @Test
    fun clock_is_the_home_page_and_media_is_the_left_swipe_destination() {
        assertEquals(SimpleTopCarouselPolicy.CLOCK_PAGE, SimpleTopCarouselPolicy.homePage())
        assertEquals(
            SimpleTopCarouselPolicy.MEDIA_PAGE,
            SimpleTopCarouselPolicy.pageAfterSwipe(SimpleTopCarouselPolicy.CLOCK_PAGE, deltaX = -180f, widthPx = 600f)
        )
    }

    @Test
    fun media_sessions_are_polled_only_while_the_media_page_is_visible() {
        assertFalse(SimpleTopCarouselPolicy.shouldPollMedia(SimpleTopCarouselPolicy.CLOCK_PAGE))
        assertTrue(SimpleTopCarouselPolicy.shouldPollMedia(SimpleTopCarouselPolicy.MEDIA_PAGE))
    }

    @Test
    fun short_or_vertical_motion_does_not_change_pages() {
        assertEquals(
            SimpleTopCarouselPolicy.MEDIA_PAGE,
            SimpleTopCarouselPolicy.pageAfterSwipe(SimpleTopCarouselPolicy.CLOCK_PAGE, deltaX = -60f, widthPx = 600f)
        )
        assertEquals(
            SimpleTopCarouselPolicy.CLOCK_PAGE,
            SimpleTopCarouselPolicy.pageAfterSwipe(SimpleTopCarouselPolicy.CLOCK_PAGE, deltaX = -40f, widthPx = 600f)
        )
        assertFalse(SimpleTopCarouselPolicy.isHorizontalSwipe(deltaX = -180f, deltaY = 240f, widthPx = 600f))
    }

    @Test
    fun right_swipe_from_media_returns_to_clock_and_never_moves_past_clock() {
        assertEquals(
            SimpleTopCarouselPolicy.CLOCK_PAGE,
            SimpleTopCarouselPolicy.pageAfterSwipe(SimpleTopCarouselPolicy.MEDIA_PAGE, deltaX = 180f, widthPx = 600f)
        )
        assertEquals(
            SimpleTopCarouselPolicy.CLOCK_PAGE,
            SimpleTopCarouselPolicy.pageAfterSwipe(SimpleTopCarouselPolicy.CLOCK_PAGE, deltaX = 180f, widthPx = 600f)
        )
    }

    @Test
    fun scrub_progress_maps_to_a_clamped_media_position() {
        assertEquals(60_000L, SimpleTopCarouselPolicy.seekPositionMs(progress = 500, max = 1000, durationMs = 120_000L))
        assertEquals(120_000L, SimpleTopCarouselPolicy.seekPositionMs(progress = 1200, max = 1000, durationMs = 120_000L))
        assertEquals(0L, SimpleTopCarouselPolicy.seekPositionMs(progress = 500, max = 0, durationMs = 120_000L))
    }

    @Test
    fun remaining_time_formats_and_clamps_cleanly() {
        assertEquals("-1:05", SimpleTopCarouselPolicy.remainingTimeText(positionMs = 55_000L, durationMs = 120_000L))
        assertEquals("-1:00:00", SimpleTopCarouselPolicy.remainingTimeText(positionMs = 0L, durationMs = 3_600_000L))
        assertEquals("", SimpleTopCarouselPolicy.remainingTimeText(positionMs = 0L, durationMs = 0L))
        assertEquals("-0:00", SimpleTopCarouselPolicy.remainingTimeText(positionMs = 130_000L, durationMs = 120_000L))
    }

    @Test
    fun media_text_has_a_stable_empty_state() {
        assertEquals("Nothing playing", SimpleTopCarouselPolicy.primaryText(title = null, appLabel = null))
        assertEquals("Unknown track", SimpleTopCarouselPolicy.primaryText(title = "", appLabel = "Spotify"))
        assertEquals("A Song", SimpleTopCarouselPolicy.primaryText(title = "A Song", appLabel = "Spotify"))
        assertTrue(SimpleTopCarouselPolicy.isHorizontalSwipe(deltaX = -180f, deltaY = 20f, widthPx = 600f))
    }

    @Test
    fun media_card_distinguishes_tap_from_swipe_and_vertical_drift() {
        val slop = 24f
        // Short tap within touch slop: opens the source app, never navigates.
        assertEquals(
            SimpleTopCarouselPolicy.MediaCardGesture.TAP,
            SimpleTopCarouselPolicy.mediaCardGesture(deltaX = 6f, deltaY = -4f, widthPx = 600f, touchSlopPx = slop)
        )
        assertEquals(
            SimpleTopCarouselPolicy.MediaCardGesture.TAP,
            SimpleTopCarouselPolicy.mediaCardGesture(deltaX = 0f, deltaY = 0f, widthPx = 600f, touchSlopPx = slop)
        )
        // Horizontal swipe on the media page: carousel navigation, not a tap.
        assertEquals(
            SimpleTopCarouselPolicy.MediaCardGesture.HORIZONTAL_SWIPE,
            SimpleTopCarouselPolicy.mediaCardGesture(deltaX = 180f, deltaY = 20f, widthPx = 600f, touchSlopPx = slop)
        )
        assertEquals(
            SimpleTopCarouselPolicy.MediaCardGesture.HORIZONTAL_SWIPE,
            SimpleTopCarouselPolicy.mediaCardGesture(deltaX = -180f, deltaY = -30f, widthPx = 600f, touchSlopPx = slop)
        )
        // Vertical or ambiguous drift beyond slop: no action at all.
        assertEquals(
            SimpleTopCarouselPolicy.MediaCardGesture.NONE,
            SimpleTopCarouselPolicy.mediaCardGesture(deltaX = 10f, deltaY = 120f, widthPx = 600f, touchSlopPx = slop)
        )
        assertEquals(
            SimpleTopCarouselPolicy.MediaCardGesture.NONE,
            SimpleTopCarouselPolicy.mediaCardGesture(deltaX = 40f, deltaY = 40f, widthPx = 600f, touchSlopPx = slop)
        )
    }

    @Test
    fun only_a_real_source_package_is_eligible_to_launch() {
        assertTrue(SimpleTopCarouselPolicy.launchableSourcePackage("com.spotify.music"))
        assertTrue(SimpleTopCarouselPolicy.launchableSourcePackage("com.google.android.apps.youtube.music"))
        assertFalse(SimpleTopCarouselPolicy.launchableSourcePackage(null))
        assertFalse(SimpleTopCarouselPolicy.launchableSourcePackage(""))
        assertFalse(SimpleTopCarouselPolicy.launchableSourcePackage("   "))
    }
}
