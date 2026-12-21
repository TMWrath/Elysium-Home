package com.tmwrath.elysiumhome

data class SidebladePresentation(
    val simple: Boolean,
    val showAppIcons: Boolean,
    val showAppSubtitles: Boolean,
    val showFavoriteLabels: Boolean,
)

object SidebladePresentationPolicy {
    fun forLauncherMode(mode: String?): SidebladePresentation = if (mode == "simple") {
        SidebladePresentation(
            simple = true,
            showAppIcons = false,
            showAppSubtitles = false,
            showFavoriteLabels = true,
        )
    } else {
        SidebladePresentation(
            simple = false,
            showAppIcons = true,
            showAppSubtitles = true,
            showFavoriteLabels = false,
        )
    }
}

enum class SimpleAppAction {
    ADD_TO_FOLDER,
    TOGGLE_FAVORITE,
    APP_INFO,
    UNINSTALL,
    DISABLE,
}

object SimpleAppActionPolicy {
    fun actions(systemApp: Boolean): List<SimpleAppAction> = listOf(
        SimpleAppAction.ADD_TO_FOLDER,
        SimpleAppAction.TOGGLE_FAVORITE,
        SimpleAppAction.APP_INFO,
        if (systemApp) SimpleAppAction.DISABLE else SimpleAppAction.UNINSTALL,
    )
}
