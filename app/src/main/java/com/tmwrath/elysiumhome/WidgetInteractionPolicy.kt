package com.tmwrath.elysiumhome

import kotlin.math.roundToInt

object WidgetInteractionPolicy {
    data class DropCell(val column: Int, val row: Int)

    fun shouldRetainUnconsumedGesture(actionIsDown: Boolean): Boolean = actionIsDown

    fun shouldInterceptHomeWidgetGesture(actionIsDown: Boolean, childInteractionAllowed: Boolean): Boolean =
        actionIsDown && !childInteractionAllowed

    fun shouldSelectHomeWidget(longPressCompleted: Boolean): Boolean = longPressCompleted

    fun shouldStartPickerPlacement(longPressCompleted: Boolean): Boolean = longPressCompleted

    fun shouldBeginPickerDrag(longPressCompleted: Boolean): Boolean = longPressCompleted

    fun shouldAutoPlaceFromPicker(longPressCompleted: Boolean): Boolean = false

    fun homeDropCell(
        dropX: Float,
        dropY: Float,
        cellWidth: Int,
        cellHeight: Int,
        columns: Int,
        rows: Int,
        spanColumns: Int,
        spanRows: Int,
        anchorX: Float = 0f,
        anchorY: Float = 0f
    ): DropCell {
        val maxColumn = (columns - spanColumns).coerceAtLeast(0)
        val maxRow = (rows - spanRows).coerceAtLeast(0)
        return DropCell(
            column = ((dropX - anchorX) / cellWidth.coerceAtLeast(1)).roundToInt().coerceIn(0, maxColumn),
            row = ((dropY - anchorY) / cellHeight.coerceAtLeast(1)).roundToInt().coerceIn(0, maxRow)
        )
    }

    fun shouldSelectNewlyPlacedWidget(longPressCompleted: Boolean): Boolean = longPressCompleted

    fun shouldBeginDrag(isEditModeActive: Boolean, crossedTouchSlop: Boolean): Boolean =
        isEditModeActive && crossedTouchSlop
}
