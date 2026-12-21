package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperCanvasPolicyTest {
    @Test
    fun `canvas backend stays hardware while switching between EdenAura and static wallpaper`() {
        val edenAura = WallpaperCanvasPolicy.modeFor("built_in_animated:eden_aura", 35)
        val static = WallpaperCanvasPolicy.modeFor("built_in_preset", 35)

        assertEquals(WallpaperCanvasMode.HARDWARE, edenAura)
        assertEquals(edenAura, static)
    }

    @Test
    fun `pre Oreo devices retain software canvas`() {
        assertEquals(WallpaperCanvasMode.SOFTWARE, WallpaperCanvasPolicy.modeFor("built_in_animated:eden_aura", 25))
        assertEquals(WallpaperCanvasMode.SOFTWARE, WallpaperCanvasPolicy.modeFor("built_in_preset", 25))
    }
}
