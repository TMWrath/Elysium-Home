package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperViewportLayoutTest {
    @Test
    fun portraitSourceFitsCompletelyInsideTallViewportAndStaysCentered() {
        val result = WallpaperViewportLayout.fit(
            sourceWidth = 1122,
            sourceHeight = 1402,
            viewportWidth = 1080,
            viewportHeight = 2364
        )

        assertEquals(IntBounds(0, 507, 1080, 1857), result)
        assertEquals(1080, result.width)
        assertEquals(1350, result.height)
        assertEquals(540, result.centerX)
        assertEquals(1182, result.centerY)
    }

    @Test
    fun wideSourceFitsCompletelyInsidePortraitViewportWithoutOffscreenPixels() {
        val result = WallpaperViewportLayout.fit(
            sourceWidth = 2000,
            sourceHeight = 1000,
            viewportWidth = 1080,
            viewportHeight = 2364
        )

        assertEquals(IntBounds(0, 912, 1080, 1452), result)
        assertTrue(result.left >= 0)
        assertTrue(result.top >= 0)
        assertTrue(result.right <= 1080)
        assertTrue(result.bottom <= 2364)
    }

    @Test
    fun compensatesForSystemZoomInsideTheVisibleViewport() {
        val result = WallpaperViewportLayout.fit(
            sourceWidth = 1080,
            sourceHeight = 2364,
            viewportWidth = 1080,
            viewportHeight = 2364,
            systemScale = 1.1f
        )

        assertEquals(IntBounds(49, 107, 1031, 2256), result)
        assertEquals(540, result.centerX)
        assertEquals(1181, result.centerY)
    }

    @Test
    fun fillCoversTheEntireViewportAndCentersOverflow() {
        val result = WallpaperViewportLayout.layout(
            sourceWidth = 1122,
            sourceHeight = 1402,
            viewportWidth = 1080,
            viewportHeight = 2364,
            fill = true
        )

        assertEquals(IntBounds(-406, 0, 1486, 2364), result)
        assertEquals(540, result.centerX)
        assertEquals(1182, result.centerY)
    }

    @Test
    fun manualZoomScalesFromFitAndKeepsTheImageCentered() {
        val result = WallpaperViewportLayout.layout(
            sourceWidth = 1122,
            sourceHeight = 1402,
            viewportWidth = 1080,
            viewportHeight = 2364,
            userScale = 1.5f
        )

        assertEquals(IntBounds(-270, 170, 1350, 2194), result)
        assertEquals(540, result.centerX)
        assertEquals(1182, result.centerY)
    }

    @Test
    fun horizontalPositionMovesAcrossOverflowWithoutExposingEmptySpace() {
        val left = WallpaperViewportLayout.layout(
            sourceWidth = 1122,
            sourceHeight = 1402,
            viewportWidth = 1080,
            viewportHeight = 2364,
            fill = true,
            horizontalPosition = 0f
        )
        val center = WallpaperViewportLayout.layout(
            sourceWidth = 1122,
            sourceHeight = 1402,
            viewportWidth = 1080,
            viewportHeight = 2364,
            fill = true,
            horizontalPosition = 0.5f
        )
        val right = WallpaperViewportLayout.layout(
            sourceWidth = 1122,
            sourceHeight = 1402,
            viewportWidth = 1080,
            viewportHeight = 2364,
            fill = true,
            horizontalPosition = 1f
        )

        assertEquals(IntBounds(0, 0, 1892, 2364), left)
        assertEquals(IntBounds(-406, 0, 1486, 2364), center)
        assertEquals(IntBounds(-812, 0, 1080, 2364), right)
    }

    @Test
    fun horizontalPositionHasNoEffectWhenThereIsNoHorizontalOverflow() {
        val result = WallpaperViewportLayout.layout(
            sourceWidth = 1122,
            sourceHeight = 1402,
            viewportWidth = 1080,
            viewportHeight = 2364,
            horizontalPosition = 1f
        )

        assertEquals(IntBounds(0, 507, 1080, 1857), result)
    }

    @Test
    fun layoutUsesOnlyCurrentViewportWhenDisplayChanges() {
        val folded = WallpaperViewportLayout.fit(1122, 1402, 1080, 2364)
        val unfolded = WallpaperViewportLayout.fit(1122, 1402, 2076, 2152)

        assertEquals(IntBounds(0, 507, 1080, 1857), folded)
        assertEquals(IntBounds(177, 0, 1899, 2152), unfolded)
        assertTrue(unfolded.right <= 2076)
        assertTrue(unfolded.bottom <= 2152)
    }

    @Test
    fun currentSurfaceSizeWinsWhenDisplayMetricsAreStillPortraitAfterLandscapeRotation() {
        val viewport = WallpaperViewportLayout.currentViewport(
            surfaceWidth = 2364,
            surfaceHeight = 1080,
            fallbackWidth = 1080,
            fallbackHeight = 2364
        )

        assertEquals(IntBounds(0, 0, 2364, 1080), viewport)
    }
}
