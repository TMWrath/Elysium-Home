package com.tmwrath.elysiumhome

import com.tmwrath.elysiumhome.workspaces.DEMO_WORKSPACE_ID
import com.tmwrath.elysiumhome.workspaces.WorkspaceSummary

object DemoShowcaseVisibility {
    const val PREF_ENABLED = "debug_demo_showcase_enabled"

    fun visibleWorkspaces(
        workspaces: List<WorkspaceSummary>,
        enabled: Boolean
    ): List<WorkspaceSummary> = if (enabled) {
        workspaces
    } else {
        workspaces.filterNot { it.id == DEMO_WORKSPACE_ID }
    }

    fun userWorkspaceCount(workspaces: List<WorkspaceSummary>): Int =
        workspaces.count { it.id != DEMO_WORKSPACE_ID }

    fun fallbackWorkspaceId(
        workspaces: List<WorkspaceSummary>,
        activeWorkspaceId: String,
        enabled: Boolean
    ): String? = if (!enabled && activeWorkspaceId == DEMO_WORKSPACE_ID) {
        workspaces.firstOrNull { it.id != DEMO_WORKSPACE_ID }?.id
    } else {
        null
    }
}
