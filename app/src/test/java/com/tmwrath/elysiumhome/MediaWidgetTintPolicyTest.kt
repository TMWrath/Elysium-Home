package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaWidgetTintPolicyTest {
    private val wallpaper = 0xFF334455.toInt()
    private val art = 0xFFAA2233.toInt()

    @Test
    fun `pref value maps to a known source with wallpaper as the default`() {
        assertEquals(MediaWidgetTintPolicy.SOURCE_WALLPAPER, MediaWidgetTintPolicy.sourceFromPref(null))
        assertEquals(MediaWidgetTintPolicy.SOURCE_WALLPAPER, MediaWidgetTintPolicy.sourceFromPref("wallpaper"))
        assertEquals(MediaWidgetTintPolicy.SOURCE_ALBUM_ART, MediaWidgetTintPolicy.sourceFromPref("album_art"))
        assertEquals(MediaWidgetTintPolicy.SOURCE_ALBUM_ART_BACKGROUND, MediaWidgetTintPolicy.sourceFromPref("album_art_background"))
        // Unknown/garbage persisted values must never select album art.
        assertEquals(MediaWidgetTintPolicy.SOURCE_WALLPAPER, MediaWidgetTintPolicy.sourceFromPref("neon"))
        assertEquals(MediaWidgetTintPolicy.SOURCE_WALLPAPER, MediaWidgetTintPolicy.sourceFromPref(""))
    }

    @Test
    fun `labels stay human readable for the settings chooser`() {
        assertEquals("Wallpaper", MediaWidgetTintPolicy.sourceLabel(MediaWidgetTintPolicy.SOURCE_WALLPAPER))
        assertEquals("Album art", MediaWidgetTintPolicy.sourceLabel(MediaWidgetTintPolicy.SOURCE_ALBUM_ART))
        assertEquals("Album art background", MediaWidgetTintPolicy.sourceLabel(MediaWidgetTintPolicy.SOURCE_ALBUM_ART_BACKGROUND))
    }

    @Test
    fun `wallpaper source always uses the wallpaper color even when art is available`() {
        assertEquals(wallpaper, MediaWidgetTintPolicy.resolveTint(MediaWidgetTintPolicy.SOURCE_WALLPAPER, art, wallpaper))
        assertEquals(wallpaper, MediaWidgetTintPolicy.resolveTint(MediaWidgetTintPolicy.SOURCE_WALLPAPER, null, wallpaper))
    }

    @Test
    fun `album art source uses the art color when present`() {
        assertEquals(art, MediaWidgetTintPolicy.resolveTint(MediaWidgetTintPolicy.SOURCE_ALBUM_ART, art, wallpaper))
    }

    @Test
    fun `album art source falls back to wallpaper when art is absent`() {
        assertEquals(wallpaper, MediaWidgetTintPolicy.resolveTint(MediaWidgetTintPolicy.SOURCE_ALBUM_ART, null, wallpaper))
    }

    @Test
    fun `available album art gets a visibly colored panel while fallback keeps normal surface strength`() {
        assertEquals(0.28f, MediaWidgetTintPolicy.panelLightness(MediaWidgetTintPolicy.SOURCE_ALBUM_ART, art), 0.001f)
        assertEquals(0.04f, MediaWidgetTintPolicy.panelLightness(MediaWidgetTintPolicy.SOURCE_ALBUM_ART, null), 0.001f)
        assertEquals(0.04f, MediaWidgetTintPolicy.panelLightness(MediaWidgetTintPolicy.SOURCE_WALLPAPER, art), 0.001f)
    }

    @Test
    fun `album art background mode requests translucent artwork only while artwork is available`() {
        assertEquals(true, MediaWidgetTintPolicy.showsAlbumArtBackground(MediaWidgetTintPolicy.SOURCE_ALBUM_ART_BACKGROUND, true))
        assertEquals(false, MediaWidgetTintPolicy.showsAlbumArtBackground(MediaWidgetTintPolicy.SOURCE_ALBUM_ART_BACKGROUND, false))
        assertEquals(false, MediaWidgetTintPolicy.showsAlbumArtBackground(MediaWidgetTintPolicy.SOURCE_ALBUM_ART, true))
        assertEquals(0.42f, MediaWidgetTintPolicy.albumArtBackgroundAlpha(), 0.001f)
    }

    @Test
    fun `dominantColor returns null when no pixels are usable`() {
        assertNull(MediaWidgetTintPolicy.dominantColor(intArrayOf()))
        // Fully transparent pixels carry no color.
        assertNull(MediaWidgetTintPolicy.dominantColor(intArrayOf(0x00FF0000, 0x0000FF00)))
        // Near-black and near-white art gives no usable hue.
        assertNull(MediaWidgetTintPolicy.dominantColor(intArrayOf(0xFF050505.toInt(), 0xFF0F0F0F.toInt())))
        assertNull(MediaWidgetTintPolicy.dominantColor(intArrayOf(0xFFFFFFFF.toInt(), 0xFFFEFEFE.toInt())))
    }

    @Test
    fun `dominantColor averages a uniform grid back to that color`() {
        val pixels = IntArray(16) { 0xFFAA2233.toInt() }
        assertEquals(0xFFAA2233.toInt(), MediaWidgetTintPolicy.dominantColor(pixels))
    }

    @Test
    fun `dominantColor averages mixed opaque hues deterministically and keeps full alpha`() {
        val pixels = intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt())
        assertEquals(0xFF7F007F.toInt(), MediaWidgetTintPolicy.dominantColor(pixels))
    }

    @Test
    fun `dominantColor skips unusable pixels but still averages the rest`() {
        val pixels = intArrayOf(
            0x00FF0000, // transparent
            0xFF000000.toInt(), // near-black
            0xFFFFFFFF.toInt(), // near-white
            0xFFAA2233.toInt(), // usable
        )
        assertEquals(0xFFAA2233.toInt(), MediaWidgetTintPolicy.dominantColor(pixels))
    }
}
