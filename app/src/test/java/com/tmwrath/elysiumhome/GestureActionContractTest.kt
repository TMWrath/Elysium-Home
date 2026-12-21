package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureActionContractTest {
    @Test
    fun builtInActionsIncludeLauncherSurfaceToggles() {
        assertTrue(GestureActionContract.builtIns.contains(GestureAction.NONE))
        assertTrue(GestureActionContract.builtIns.contains(GestureAction.OPEN_APP_DRAWER))
        assertTrue(GestureActionContract.builtIns.contains(GestureAction.OPEN_SETTINGS))
        assertTrue(GestureActionContract.builtIns.contains(GestureAction.TOGGLE_DOCK))
        assertTrue(GestureActionContract.builtIns.contains(GestureAction.TOGGLE_WIDGET_SIDEBAR))
        assertTrue(GestureActionContract.builtIns.contains(GestureAction.OPEN_SIDEBLADE))
    }

    @Test
    fun appActionRoundTripsComponentAndReadableLabel() {
        val stored = GestureActionContract.app("com.example/.MainActivity")
        assertEquals("app:com.example/.MainActivity", stored)
        assertEquals("Open app · Example", GestureActionContract.label(stored, mapOf("com.example/.MainActivity" to "Example"), emptyMap()))
        assertEquals("com.example/.MainActivity", GestureActionContract.appComponent(stored))
    }

    @Test
    fun workspaceActionRoundTripsIdAndReadableLabel() {
        val stored = GestureActionContract.workspace("workspace-2")
        assertEquals("workspace:workspace-2", stored)
        assertEquals("Switch workspace · Night", GestureActionContract.label(stored, emptyMap(), mapOf("workspace-2" to "Night")))
        assertEquals("workspace-2", GestureActionContract.workspaceId(stored))
    }
}
