package com.tmwrath.elysiumhome

enum class ElysiumIntroArtwork {
    NONE,
    ELYSIUM_LOGO,
    MODE_SELECTION,
}

data class ElysiumIntroPage(
    val title: String,
    val body: String,
    val symbol: String,
    val artwork: ElysiumIntroArtwork = ElysiumIntroArtwork.NONE,
)

object ElysiumFirstRunIntro {
    const val COMPLETED_PREF_KEY = "elysium_first_run_intro_complete_v1"
    const val MODE_SIMPLE = "simple"
    const val MODE_NORMAL = "normal"

    val pages = listOf(
        ElysiumIntroPage(
            title = "Your home should feel like yours.",
            body = "Elysium keeps the interface quiet, leaving room for the art, memories, and atmosphere you chose.",
            symbol = "",
        ),
        ElysiumIntroPage(
            title = "Everything you need. Only when you need it.",
            body = "Use gestures, workspaces, widgets, folders, and Sideblade without crowding your home screen.",
            symbol = "",
        ),
        ElysiumIntroPage(
            title = "Welcome to Elysium",
            body = "",
            symbol = "",
            artwork = ElysiumIntroArtwork.ELYSIUM_LOGO,
        ),
        ElysiumIntroPage(
            title = "Choose your home",
            body = "Start simple or open the full Elysium experience. You can switch modes later in Settings.",
            symbol = "",
            artwork = ElysiumIntroArtwork.MODE_SELECTION,
        ),
    )

    fun shouldShow(completed: Boolean): Boolean = !completed
    fun isFinalPage(index: Int): Boolean = index == pages.lastIndex
}

/** What the view must do after a session state change. */
sealed interface ElysiumIntroAction {
    /** Navigate to [pageIndex]; the only action allowed to render a page. */
    data class ShowPage(val pageIndex: Int) : ElysiumIntroAction

    /** A mode card was tapped on the final page: update highlight/CTA in place, never re-render. */
    object RefreshModeSelection : ElysiumIntroAction

    /** Final page confirmed with [mode]; onboarding is done. */
    data class Complete(val mode: String) : ElysiumIntroAction

    /** Input rejected (mode tap before the final page, or Enter pressed with no mode chosen). */
    object Ignored : ElysiumIntroAction
}

/**
 * Onboarding navigation state. Selecting a home style is an in-place selection, not navigation:
 * it must never rebuild or re-render the page, so no intermediate page can flash while advancing.
 */
class ElysiumIntroSession {
    var pageIndex = 0
        private set
    var selectedMode: String? = null
        private set

    fun selectMode(mode: String): ElysiumIntroAction {
        if (!ElysiumFirstRunIntro.isFinalPage(pageIndex)) return ElysiumIntroAction.Ignored
        selectedMode = mode
        return ElysiumIntroAction.RefreshModeSelection
    }

    fun advance(): ElysiumIntroAction {
        if (ElysiumFirstRunIntro.isFinalPage(pageIndex)) {
            val mode = selectedMode ?: return ElysiumIntroAction.Ignored
            return ElysiumIntroAction.Complete(mode)
        }
        pageIndex++
        return ElysiumIntroAction.ShowPage(pageIndex)
    }
}
