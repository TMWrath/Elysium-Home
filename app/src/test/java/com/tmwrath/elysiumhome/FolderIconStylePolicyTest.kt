package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Contract tests for [FolderIconStylePolicy] — the pure style-resolution decisions MainActivity and
 * SidebladeService now share. These lock in the parity rules: Follow Default Style inherits the
 * whole global default config, a per-folder override wins when not following, and a "Default" icon
 * source borrows the global default's icon key (silhouette + glyph) instead of its own stale key.
 */
class FolderIconStylePolicyTest {

    private val defaultStyle = FolderStyleConfig(
        iconSource = FolderIconSource.BUILT_IN,
        builtInIconKey = "circle",
        showAppPreviewGrid = true,
        transparencyPercent = 55
    )

    @Test
    fun `followDefaultStyle inherits the entire global default style`() {
        val own = FolderStyleConfig(builtInIconKey = "square", transparencyPercent = 100)
        val effective = FolderIconStylePolicy.effectiveFolderStyle(true, own, defaultStyle)
        assertSame(defaultStyle, effective)
    }

    @Test
    fun `not following default style keeps the folder's own override`() {
        val own = FolderStyleConfig(builtInIconKey = "rounded", transparencyPercent = 20)
        val effective = FolderIconStylePolicy.effectiveFolderStyle(false, own, defaultStyle)
        assertSame(own, effective)
    }

    @Test
    fun `default icon source borrows the global default icon key`() {
        val style = FolderStyleConfig(iconSource = FolderIconSource.DEFAULT, builtInIconKey = "square")
        assertEquals("circle", FolderIconStylePolicy.effectiveIconKey(style, defaultStyle))
    }

    @Test
    fun `built-in icon source keeps the folder's own icon key`() {
        val style = FolderStyleConfig(iconSource = FolderIconSource.BUILT_IN, builtInIconKey = "dots")
        assertEquals("dots", FolderIconStylePolicy.effectiveIconKey(style, defaultStyle))
    }

    @Test
    fun `custom icon source keeps the folder's own icon key for silhouette decisions`() {
        val style = FolderStyleConfig(iconSource = FolderIconSource.CUSTOM, builtInIconKey = "rounded")
        assertEquals("rounded", FolderIconStylePolicy.effectiveIconKey(style, defaultStyle))
    }

    @Test
    fun `effective icon key drives the silhouette through the shared model`() {
        val style = FolderStyleConfig(iconSource = FolderIconSource.DEFAULT, builtInIconKey = "square")
        val key = FolderIconStylePolicy.effectiveIconKey(style, defaultStyle)
        // The borrowed default key ("circle") — not the stored "square" — selects the silhouette.
        assertEquals(FolderSilhouette.CIRCLE, FolderStyleConfig.silhouetteForIconKey(key))
    }
}
