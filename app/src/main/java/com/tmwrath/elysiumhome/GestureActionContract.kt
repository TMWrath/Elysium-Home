package com.tmwrath.elysiumhome

object GestureAction {
    const val NONE = "None"
    const val OPEN_APP_DRAWER = "Open app drawer"
    const val OPEN_SETTINGS = "Open settings"
    const val TOGGLE_DOCK = "Toggle dock"
    const val TOGGLE_WIDGET_SIDEBAR = "Toggle widget sidebar"
    const val OPEN_SIDEBLADE = "Open Sideblade"
    const val DEBUG_BEEP = "Debug beep"
    const val APP_PREFIX = "app:"
    const val WORKSPACE_PREFIX = "workspace:"
}

object GestureActionContract {
    val builtIns = listOf(
        GestureAction.NONE,
        GestureAction.OPEN_APP_DRAWER,
        GestureAction.OPEN_SETTINGS,
        GestureAction.TOGGLE_DOCK,
        GestureAction.TOGGLE_WIDGET_SIDEBAR,
        GestureAction.OPEN_SIDEBLADE,
    )

    fun app(component: String): String = GestureAction.APP_PREFIX + component
    fun workspace(id: String): String = GestureAction.WORKSPACE_PREFIX + id
    fun appComponent(value: String): String? = value.takeIf { it.startsWith(GestureAction.APP_PREFIX) }?.removePrefix(GestureAction.APP_PREFIX)?.takeIf(String::isNotBlank)
    fun workspaceId(value: String): String? = value.takeIf { it.startsWith(GestureAction.WORKSPACE_PREFIX) }?.removePrefix(GestureAction.WORKSPACE_PREFIX)?.takeIf(String::isNotBlank)

    fun label(value: String, appLabels: Map<String, String>, workspaceLabels: Map<String, String>): String = when {
        appComponent(value) != null -> "Open app · ${appLabels[appComponent(value)] ?: "Unavailable app"}"
        workspaceId(value) != null -> "Switch workspace · ${workspaceLabels[workspaceId(value)] ?: "Unavailable workspace"}"
        else -> value
    }
}
