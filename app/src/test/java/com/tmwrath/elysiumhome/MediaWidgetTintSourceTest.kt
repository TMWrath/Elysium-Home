package com.tmwrath.elysiumhome

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source-level wiring checks for the media widget tint source feature in MainActivity. */
class MediaWidgetTintSourceTest {
    private val source = File("src/main/java/com/tmwrath/elysiumhome/MainActivity.kt").readText()

    @Test
    fun `media widget card tint resolves through the policy with wallpaper fallback`() {
        assertTrue(source.contains("MediaWidgetTintPolicy.resolveTint("))
        assertTrue(source.contains("MediaWidgetTintPolicy.sourceFromPref(prefs.getString(MediaWidgetTintPolicy.PREF_KEY"))
        // The card background keeps the exact existing alpha/lightness; only the tint source moves.
        assertTrue(source.contains("MediaWidgetTintPolicy.resolveTint(source, simpleMediaAlbumArtTint, surfaceTint())"))
        assertTrue(source.contains("tintedSurfaceColor(tint, 190, MediaWidgetTintPolicy.panelLightness(source, simpleMediaAlbumArtTint))"))
        assertTrue(source.contains("mediaBindings.publish(MediaPaint(panel,"))
        assertTrue(source.contains("bindWhileAttached(mediaBindings) { state ->"))
        assertTrue(source.contains("background = roundPanel(state.panel, 18)"))
    }

    @Test
    fun `album art is read from media metadata and reduced by the pure policy`() {
        assertTrue(source.contains("MediaMetadata.METADATA_KEY_ALBUM_ART"))
        assertTrue(source.contains("MediaWidgetTintPolicy.dominantColor(pixels)"))
        assertTrue(source.contains("applySimpleMediaTint()"))
    }

    @Test
    fun `settings expose the tint source as Media widget color with Wallpaper and Album art choices`() {
        assertTrue(source.contains("\"Media widget color\""))
        assertTrue(source.contains("MediaWidgetTintPolicy.SOURCE_WALLPAPER"))
        assertTrue(source.contains("MediaWidgetTintPolicy.SOURCE_ALBUM_ART"))
    }
}
