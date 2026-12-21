package com.tmwrath.elysiumhome

import com.tmwrath.elysiumhome.workspaces.DEMO_WORKSPACE_ID
import com.tmwrath.elysiumhome.workspaces.WorkspaceSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DemoShowcaseVisibilityTest {
    private val main = WorkspaceSummary("main", "Main", 0)
    private val work = WorkspaceSummary("work", "Work", 1)
    private val demo = WorkspaceSummary(DEMO_WORKSPACE_ID, "Demo Showcase", 2)

    @Test fun `showcase is hidden by default while normal workspaces remain`() {
        assertEquals(listOf(main, work), DemoShowcaseVisibility.visibleWorkspaces(listOf(main, work, demo), enabled = false))
    }

    @Test fun `enabled showcase remains visible`() {
        assertEquals(listOf(main, work, demo), DemoShowcaseVisibility.visibleWorkspaces(listOf(main, work, demo), enabled = true))
    }

    @Test fun `disabling while demo is active selects first normal workspace`() {
        assertEquals("main", DemoShowcaseVisibility.fallbackWorkspaceId(listOf(main, work, demo), DEMO_WORKSPACE_ID, enabled = false))
    }

    @Test fun `showcase never counts toward user workspace capacity`() {
        assertEquals(2, DemoShowcaseVisibility.userWorkspaceCount(listOf(main, work, demo)))
    }

    @Test fun `no fallback is needed unless hidden demo is active`() {
        assertNull(DemoShowcaseVisibility.fallbackWorkspaceId(listOf(main, work, demo), "work", enabled = false))
        assertNull(DemoShowcaseVisibility.fallbackWorkspaceId(listOf(main, work, demo), DEMO_WORKSPACE_ID, enabled = true))
    }
}
