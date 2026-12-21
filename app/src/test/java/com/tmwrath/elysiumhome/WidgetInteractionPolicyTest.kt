package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetInteractionPolicyTest {
    @Test
    fun `widget container retains an unconsumed down gesture for long press movement`() {
        assertTrue(WidgetInteractionPolicy.shouldRetainUnconsumedGesture(actionIsDown = true))
        assertFalse(WidgetInteractionPolicy.shouldRetainUnconsumedGesture(actionIsDown = false))
    }

    @Test
    fun `home widget wrapper intercepts the initial touch so a tap reaches neither selection nor content`() {
        assertTrue(WidgetInteractionPolicy.shouldInterceptHomeWidgetGesture(actionIsDown = true, childInteractionAllowed = false))
        assertFalse(WidgetInteractionPolicy.shouldInterceptHomeWidgetGesture(actionIsDown = false, childInteractionAllowed = false))
    }

    @Test
    fun `interactive internal widget passes its initial touch to media controls`() {
        assertFalse(WidgetInteractionPolicy.shouldInterceptHomeWidgetGesture(actionIsDown = true, childInteractionAllowed = true))
    }

    @Test
    fun `an edited widget begins moving as soon as a new gesture crosses touch slop`() {
        assertTrue(WidgetInteractionPolicy.shouldBeginDrag(isEditModeActive = true, crossedTouchSlop = true))
    }

    @Test
    fun `an idle widget does not steal a normal scrolling gesture`() {
        assertFalse(WidgetInteractionPolicy.shouldBeginDrag(isEditModeActive = false, crossedTouchSlop = true))
    }

    @Test
    fun `an edited widget still permits a tap before touch slop is crossed`() {
        assertFalse(WidgetInteractionPolicy.shouldBeginDrag(isEditModeActive = true, crossedTouchSlop = false))
    }

    @Test
    fun `home widget selection is armed only by a completed long press`() {
        assertFalse(WidgetInteractionPolicy.shouldSelectHomeWidget(longPressCompleted = false))
        assertTrue(WidgetInteractionPolicy.shouldSelectHomeWidget(longPressCompleted = true))
    }

    @Test
    fun `widget picker tap never selects or adds a widget`() {
        assertFalse(WidgetInteractionPolicy.shouldStartPickerPlacement(longPressCompleted = false))
    }

    @Test
    fun `widget picker long press begins a continuous drag instead of auto placing`() {
        assertTrue(WidgetInteractionPolicy.shouldBeginPickerDrag(longPressCompleted = true))
        assertFalse(WidgetInteractionPolicy.shouldAutoPlaceFromPicker(longPressCompleted = true))
    }

    @Test
    fun `widget picker release snaps the widget bounds under the centered drag shadow`() {
        val drop = WidgetInteractionPolicy.homeDropCell(
            dropX = 170f,
            dropY = 260f,
            cellWidth = 50,
            cellHeight = 50,
            columns = 8,
            rows = 12,
            spanColumns = 3,
            spanRows = 2,
            anchorX = 75f,
            anchorY = 50f
        )

        assertTrue(drop == WidgetInteractionPolicy.DropCell(column = 2, row = 4))
    }
}
