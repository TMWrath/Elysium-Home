package com.tmwrath.elysiumhome

import kotlin.math.roundToInt

enum class WallpaperPreviewControl {
    NONE, CHANGE_IMAGE, COLOR_MATCH, FIT_FILL, TILE, RESET, HIDE_DOCK, SHOW_DOCK, ZOOM, POSITION,
    PORTRAIT_COLUMNS_DOWN, PORTRAIT_COLUMNS_UP, PORTRAIT_ROWS_DOWN, PORTRAIT_ROWS_UP,
    LANDSCAPE_COLUMNS_DOWN, LANDSCAPE_COLUMNS_UP, LANDSCAPE_ROWS_DOWN, LANDSCAPE_ROWS_UP
}

data class WallpaperPreviewDockLayout(
    val panel: PreviewBounds,
    val changeImageButton: PreviewBounds,
    val colorMatchButton: PreviewBounds,
    val fitButton: PreviewBounds,
    val resetButton: PreviewBounds,
    val hideButton: PreviewBounds,
    val restoreButton: PreviewBounds,
    val zoomTrack: PreviewBounds,
    val positionTrack: PreviewBounds,
    val tileButton: PreviewBounds,
    val portraitPreview: PreviewBounds,
    val landscapePreview: PreviewBounds,
    val portraitColumnDown: PreviewBounds,
    val portraitColumnUp: PreviewBounds,
    val portraitRowDown: PreviewBounds,
    val portraitRowUp: PreviewBounds,
    val landscapeColumnDown: PreviewBounds,
    val landscapeColumnUp: PreviewBounds,
    val landscapeRowDown: PreviewBounds,
    val landscapeRowUp: PreviewBounds,
    val showTileGrid: Boolean,
    val showFillControl: Boolean,
    val showTileControl: Boolean,
    val showColorMatchControl: Boolean
) {
    fun hitTest(x: Int, y: Int): WallpaperPreviewControl = when {
        resetButton.contains(x, y) -> WallpaperPreviewControl.RESET
        hideButton.contains(x, y) -> WallpaperPreviewControl.HIDE_DOCK
        changeImageButton.contains(x, y) -> WallpaperPreviewControl.CHANGE_IMAGE
        showColorMatchControl && colorMatchButton.contains(x, y) -> WallpaperPreviewControl.COLOR_MATCH
        showFillControl && fitButton.contains(x, y) -> WallpaperPreviewControl.FIT_FILL
        showTileControl && tileButton.contains(x, y) -> WallpaperPreviewControl.TILE
        showTileGrid && portraitColumnDown.contains(x, y) -> WallpaperPreviewControl.PORTRAIT_COLUMNS_DOWN
        showTileGrid && portraitColumnUp.contains(x, y) -> WallpaperPreviewControl.PORTRAIT_COLUMNS_UP
        showTileGrid && portraitRowDown.contains(x, y) -> WallpaperPreviewControl.PORTRAIT_ROWS_DOWN
        showTileGrid && portraitRowUp.contains(x, y) -> WallpaperPreviewControl.PORTRAIT_ROWS_UP
        showTileGrid && landscapeColumnDown.contains(x, y) -> WallpaperPreviewControl.LANDSCAPE_COLUMNS_DOWN
        showTileGrid && landscapeColumnUp.contains(x, y) -> WallpaperPreviewControl.LANDSCAPE_COLUMNS_UP
        showTileGrid && landscapeRowDown.contains(x, y) -> WallpaperPreviewControl.LANDSCAPE_ROWS_DOWN
        showTileGrid && landscapeRowUp.contains(x, y) -> WallpaperPreviewControl.LANDSCAPE_ROWS_UP
        zoomTrack.expanded(0, 24).contains(x, y) -> WallpaperPreviewControl.ZOOM
        positionTrack.expanded(0, 24).contains(x, y) -> WallpaperPreviewControl.POSITION
        else -> WallpaperPreviewControl.NONE
    }

    fun zoomPercentAt(x: Float): Int = (100 + normalized(x, zoomTrack) * 100).roundToInt().coerceIn(100, 200)
    fun horizontalPositionAt(x: Float): Int = (normalized(x, positionTrack) * 100).roundToInt().coerceIn(0, 100)

    private fun normalized(x: Float, track: PreviewBounds): Float =
        ((x - track.left) / (track.right - track.left).coerceAtLeast(1)).coerceIn(0f, 1f)

    companion object {
        /**
         * Mirrors Elysium's Wallpaper settings sheet, but reserves the native picker's lower region
         * for its title, confirmation button, and navigation bar. The sheet scales from folded phones
         * through unfolded/tablet viewports without relying on fixed pixels.
         */
        fun create(
            width: Int,
            height: Int,
            density: Float,
            showTileGrid: Boolean = true,
            showFillControl: Boolean = true,
            showTileControl: Boolean = true,
            showColorMatchControl: Boolean = true,
            minimumPanelHeightDp: Float = 0f
        ): WallpaperPreviewDockLayout {
            fun dp(value: Float) = (value * density).roundToInt()
            val horizontalMargin = dp(if (width / density >= 600f) 32f else 16f)
            val panelWidth = minOf(width - horizontalMargin * 2, dp(520f))
            val left = (width - panelWidth) / 2
            val right = left + panelWidth
            val fillCardOffset = 269f
            val tileCardOffset = fillCardOffset + if (showFillControl) 61f else 0f
            val gridOffset = tileCardOffset + if (showTileControl) 67f else 0f
            val contentHeight = if (showTileGrid) gridOffset + 180f else gridOffset + 19f
            val panelHeight = dp(maxOf(contentHeight, minimumPanelHeightDp))
            val nativeUiClearance = dp(178f)
            val bottom = (height - nativeUiClearance).coerceAtLeast(panelHeight + dp(16f))
            val top = bottom - panelHeight
            val innerLeft = left + dp(18f)
            val innerRight = right - dp(18f)

            val reset = PreviewBounds(innerRight - dp(78f), top + dp(16f), innerRight, top + dp(52f))
            val hide = PreviewBounds(reset.left - dp(44f), top + dp(16f), reset.left - dp(8f), top + dp(52f))
            val restore = PreviewBounds(right - dp(44f), bottom - dp(44f), right, bottom)
            val imageCardTop = top + dp(67f)
            val zoomCardTop = top + dp(147f)
            val positionCardTop = top + dp(208f)
            val fillCardTop = top + dp(fillCardOffset)
            val tileCardTop = top + dp(tileCardOffset)
            val gridTop = top + dp(gridOffset)
            val trackLeft = innerLeft + dp(18f)
            val trackRight = innerRight - dp(18f)
            val gap = dp(10f)
            val gridWidth = (innerRight - innerLeft - gap) / 2
            val portraitLeft = innerLeft
            val landscapeLeft = portraitLeft + gridWidth + gap
            fun stepperBounds(cardLeft: Int, cardRight: Int, y: Int): Array<PreviewBounds> {
                val button = dp(26f)
                return arrayOf(
                    PreviewBounds(cardLeft + dp(12f), y, cardLeft + dp(12f) + button, y + button),
                    PreviewBounds(cardRight - dp(12f) - button, y, cardRight - dp(12f), y + button)
                )
            }
            val portraitSteps = stepperBounds(portraitLeft, portraitLeft + gridWidth, gridTop + dp(108f))
            val portraitRowSteps = stepperBounds(portraitLeft, portraitLeft + gridWidth, gridTop + dp(138f))
            val landscapeSteps = stepperBounds(landscapeLeft, innerRight, gridTop + dp(108f))
            val landscapeRowSteps = stepperBounds(landscapeLeft, innerRight, gridTop + dp(138f))
            return WallpaperPreviewDockLayout(
                panel = PreviewBounds(left, top, right, bottom),
                changeImageButton = PreviewBounds(innerLeft, imageCardTop, innerLeft + (innerRight - innerLeft - gap) / 2, imageCardTop + dp(48f)),
                colorMatchButton = PreviewBounds(innerLeft + (innerRight - innerLeft + gap) / 2, imageCardTop, innerRight, imageCardTop + dp(48f)),
                fitButton = PreviewBounds(innerLeft, fillCardTop, innerRight, fillCardTop + dp(48f)),
                resetButton = reset,
                hideButton = hide,
                restoreButton = restore,
                zoomTrack = PreviewBounds(trackLeft, zoomCardTop + dp(37f), trackRight, zoomCardTop + dp(40f)),
                positionTrack = PreviewBounds(trackLeft, positionCardTop + dp(37f), trackRight, positionCardTop + dp(40f)),
                tileButton = PreviewBounds(innerLeft, tileCardTop, innerRight, tileCardTop + dp(48f)),
                portraitPreview = PreviewBounds(portraitLeft + (gridWidth - dp(52f)) / 2, gridTop + dp(8f), portraitLeft + (gridWidth + dp(52f)) / 2, gridTop + dp(102f)),
                landscapePreview = PreviewBounds(landscapeLeft + (gridWidth - dp(120f)) / 2, gridTop + dp(24f), landscapeLeft + (gridWidth + dp(120f)) / 2, gridTop + dp(96f)),
                portraitColumnDown = portraitSteps[0], portraitColumnUp = portraitSteps[1],
                portraitRowDown = portraitRowSteps[0], portraitRowUp = portraitRowSteps[1],
                landscapeColumnDown = landscapeSteps[0], landscapeColumnUp = landscapeSteps[1],
                landscapeRowDown = landscapeRowSteps[0], landscapeRowUp = landscapeRowSteps[1],
                showTileGrid = showTileGrid,
                showFillControl = showFillControl,
                showTileControl = showTileControl,
                showColorMatchControl = showColorMatchControl
            )
        }
    }
}

data class PreviewBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
    fun expanded(horizontal: Int, vertical: Int) = PreviewBounds(left - horizontal, top - vertical, right + horizontal, bottom + vertical)
}
