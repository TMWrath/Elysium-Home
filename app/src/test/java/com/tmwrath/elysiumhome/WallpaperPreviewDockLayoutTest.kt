package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPreviewDockLayoutTest {
    @Test fun `sheet stays above native preview confirmation region`() {
        val layout = WallpaperPreviewDockLayout.create(1080, 2364, 3f)
        assertEquals(PreviewBounds(48, 99, 1032, 1830), layout.panel)
        assertTrue(2364 - layout.panel.bottom >= 178 * 3)
        assertTrue(layout.zoomTrack.left >= layout.panel.left)
        assertTrue(layout.positionTrack.right <= layout.panel.right)
    }

    @Test fun `folded and unfolded previews produce valid controls`() {
        listOf(1080 to 2364, 2076 to 2152).forEach { (width, height) ->
            val layout = WallpaperPreviewDockLayout.create(width, height, 3f)
            assertTrue(layout.panel.left >= 0)
            assertTrue(layout.panel.right <= width)
            assertTrue(layout.panel.bottom <= height)
            assertTrue(layout.fitButton.width > 0)
            assertTrue(layout.resetButton.width > 0)
            assertTrue(layout.portraitPreview.width > 0)
            assertTrue(layout.portraitPreview.height > layout.portraitPreview.width * 3 / 2)
            assertTrue(layout.landscapePreview.width > layout.landscapePreview.height)
            assertTrue(layout.landscapePreview.width > layout.portraitPreview.width)
        }
    }

    @Test fun `dock hide and restore controls stay inside the panel and hit correctly`() {
        listOf(1080 to 2364, 2076 to 2152).forEach { (width, height) ->
            val layout = WallpaperPreviewDockLayout.create(width, height, 3f)
            assertTrue(layout.panel.contains(layout.hideButton.centerX, layout.hideButton.centerY))
            assertTrue(layout.panel.contains(layout.restoreButton.centerX, layout.restoreButton.centerY))
            assertEquals(WallpaperPreviewControl.HIDE_DOCK, layout.hitTest(layout.hideButton.centerX, layout.hideButton.centerY))
            assertTrue(layout.restoreButton.right <= width)
            assertTrue(layout.restoreButton.bottom <= height)
        }
    }

    @Test fun `zoom track maps continuously to 100 through 200 percent`() {
        val layout = WallpaperPreviewDockLayout.create(1080, 2364, 3f)
        assertEquals(100, layout.zoomPercentAt(layout.zoomTrack.left.toFloat()))
        assertEquals(150, layout.zoomPercentAt(layout.zoomTrack.centerX.toFloat()))
        assertEquals(200, layout.zoomPercentAt(layout.zoomTrack.right.toFloat()))
        assertEquals(100, layout.zoomPercentAt(-500f))
        assertEquals(200, layout.zoomPercentAt(5000f))
    }

    @Test fun `position track maps continuously from left to right`() {
        val layout = WallpaperPreviewDockLayout.create(1080, 2364, 3f)
        assertEquals(0, layout.horizontalPositionAt(layout.positionTrack.left.toFloat()))
        assertEquals(50, layout.horizontalPositionAt(layout.positionTrack.centerX.toFloat()))
        assertEquals(100, layout.horizontalPositionAt(layout.positionTrack.right.toFloat()))
    }

    @Test fun `EdenAura preview hides color match control`() {
        val layout = WallpaperPreviewDockLayout.create(1080, 2364, 3f, showColorMatchControl = false)
        assertEquals(WallpaperPreviewControl.NONE, layout.hitTest(layout.colorMatchButton.centerX, layout.colorMatchButton.centerY))
    }

    @Test fun `hit test distinguishes image row buttons and both sliders`() {
        val layout = WallpaperPreviewDockLayout.create(1080, 2364, 3f)
        assertEquals(WallpaperPreviewControl.FIT_FILL, layout.hitTest(layout.fitButton.centerX, layout.fitButton.centerY))
        assertEquals(WallpaperPreviewControl.RESET, layout.hitTest(layout.resetButton.centerX, layout.resetButton.centerY))
        assertEquals(WallpaperPreviewControl.CHANGE_IMAGE, layout.hitTest(layout.changeImageButton.centerX, layout.changeImageButton.centerY))
        assertEquals(WallpaperPreviewControl.COLOR_MATCH, layout.hitTest(layout.colorMatchButton.centerX, layout.colorMatchButton.centerY))
        assertEquals(WallpaperPreviewControl.ZOOM, layout.hitTest(layout.zoomTrack.centerX, layout.zoomTrack.centerY))
        assertEquals(WallpaperPreviewControl.POSITION, layout.hitTest(layout.positionTrack.centerX, layout.positionTrack.centerY))
        assertEquals(WallpaperPreviewControl.TILE, layout.hitTest(layout.tileButton.centerX, layout.tileButton.centerY))
        assertEquals(WallpaperPreviewControl.PORTRAIT_COLUMNS_DOWN, layout.hitTest(layout.portraitColumnDown.centerX, layout.portraitColumnDown.centerY))
        assertEquals(WallpaperPreviewControl.LANDSCAPE_ROWS_UP, layout.hitTest(layout.landscapeRowUp.centerX, layout.landscapeRowUp.centerY))
        assertEquals(WallpaperPreviewControl.NONE, layout.hitTest(0, 0))
    }
}
