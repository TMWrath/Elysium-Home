package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class EdenAuraRenderPathTest {
    @Test
    fun `wallpaper engine keeps hardware canvas across animated and static sources`() {
        assertEquals(
            WallpaperCanvasMode.HARDWARE,
            WallpaperCanvasPolicy.modeFor(sourceKind = "built_in_animated:eden_aura", apiLevel = 36)
        )
        assertEquals(
            WallpaperCanvasMode.HARDWARE,
            WallpaperCanvasPolicy.modeFor(sourceKind = "built_in_preset", apiLevel = 36)
        )
    }

    @Test
    fun `EdenAura falls back to software canvas below hardware lock support`() {
        assertEquals(
            WallpaperCanvasMode.SOFTWARE,
            WallpaperCanvasPolicy.modeFor(sourceKind = "built_in_animated:eden_aura", apiLevel = 25)
        )
    }

    @Test
    fun `EdenAura rasterizes at the canonical one third resolution`() {
        assertEquals(EdenAuraRasterSize(360, 800), EdenAuraRasterPolicy.sizeFor(1080, 2400))
        assertEquals(EdenAuraRasterSize(1, 1), EdenAuraRasterPolicy.sizeFor(1, 1))
    }
}
