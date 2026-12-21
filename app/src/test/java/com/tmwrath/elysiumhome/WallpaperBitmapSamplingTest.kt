package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperBitmapSamplingTest {
    @Test
    fun `large portrait art is downsampled for a card thumbnail`() {
        assertEquals(8, WallpaperBitmapSampling.sampleSize(2020, 4152, 240, 360))
    }

    @Test
    fun `wallpaper decode preserves enough pixels for the viewport`() {
        assertEquals(1, WallpaperBitmapSampling.sampleSize(3000, 4000, 1080, 2200))
    }

    @Test
    fun `small images and invalid dimensions use safe default`() {
        assertEquals(1, WallpaperBitmapSampling.sampleSize(500, 800, 1080, 2200))
        assertEquals(1, WallpaperBitmapSampling.sampleSize(0, 0, 240, 360))
    }
}
