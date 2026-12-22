package com.tmwrath.tmw

import org.junit.Assert.assertEquals
import org.junit.Test

class AiPreviewTest {
    @Test fun onlyBeastLavaAndEdenAuraDiscloseAiInPreview() {
        val designs = WallpaperGalleryCatalog.presets + WallpaperGalleryCatalog.animated
        assertEquals(listOf(BeastLava.ID, "eden_aura"), designs.filter { it.madeWithAi }.map { it.animatedRenderer })
    }
}
