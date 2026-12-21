package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveModeGridPolicyTest {

    @Test
    fun sidebarGridHiddenWhenNoWidgetIsBeingEdited() {
        assertFalse(MoveModeGridPolicy.sidebarGridVisible(activeWidgetEditId = null))
    }

    @Test
    fun sidebarGridVisibleWhileWidgetMovedOrResized() {
        assertTrue(MoveModeGridPolicy.sidebarGridVisible(activeWidgetEditId = "widget-1"))
    }

    @Test
    fun homeIconGridHiddenWhenNoHomeItemIsMoving() {
        assertFalse(MoveModeGridPolicy.homeIconGridVisible(homeMoveItemId = null))
    }

    @Test
    fun homeIconGridVisibleWhileHomeItemMoving() {
        assertTrue(MoveModeGridPolicy.homeIconGridVisible(homeMoveItemId = "home-1"))
    }

    @Test
    fun homeWidgetGridHiddenWhenNoWidgetIsBeingEdited() {
        assertFalse(MoveModeGridPolicy.homeWidgetGridVisible(activeWidgetEditId = null))
    }

    @Test
    fun homeWidgetGridVisibleWhileWidgetMovedOrResized() {
        assertTrue(MoveModeGridPolicy.homeWidgetGridVisible(activeWidgetEditId = "widget-2"))
    }

    @Test
    fun postDropMenuShownOnlyWithLiveItemAndFreshAnchor() {
        // The dragged view is stale after the rebuild; the menu needs the moved item to still
        // exist AND its freshly laid-out replacement view re-resolved by stable id.
        assertTrue(MoveModeGridPolicy.shouldShowPostDropMenu(itemStillExists = true, freshAnchorResolved = true))
        assertFalse(MoveModeGridPolicy.shouldShowPostDropMenu(itemStillExists = true, freshAnchorResolved = false))
        assertFalse(MoveModeGridPolicy.shouldShowPostDropMenu(itemStillExists = false, freshAnchorResolved = true))
        assertFalse(MoveModeGridPolicy.shouldShowPostDropMenu(itemStillExists = false, freshAnchorResolved = false))
    }
}
