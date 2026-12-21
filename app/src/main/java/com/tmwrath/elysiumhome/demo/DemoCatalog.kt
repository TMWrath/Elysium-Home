package com.tmwrath.elysiumhome.demo

/** Immutable, versioned public showcase. It contains no package names or user-derived state. */
data class DemoApp(
    val id: String,
    val label: String,
    val glyph: String,
    val color: Long,
    /** Bundled public artwork for a real T.M. Wrath product; null keeps the fictional glyph tile. */
    val iconResource: String? = null
) {
    val componentName: String get() = "demo.elysium/$id"
}
data class DemoFolder(val id: String, val name: String, val childKeys: List<String>)
data class DemoHomeItem(val id: String, val key: String, val col: Int, val row: Int)
data class DemoWidget(val id: String, val kind: DemoWidgetKind, val col: Int, val row: Int, val spanCols: Int, val spanRows: Int)
enum class DemoWidgetKind { AGENDA, NOW_PLAYING, WEATHER, FOCUS }
data class DemoWallpaper(val title: String, val homeUri: String, val lockUri: String?)
data class DemoShowcase(
    val version: Int,
    val cityName: String,
    val dockEnabled: Boolean,
    val sidebladeEnabled: Boolean,
    val wallpaper: DemoWallpaper,
    val apps: List<DemoApp>,
    val folders: List<DemoFolder>,
    val homeItems: List<DemoHomeItem>,
    val dockSlots: List<String?>,
    val favoriteKeys: List<String>,
    val homeWidgets: List<DemoWidget>,
    val sidebarWidgets: List<DemoWidget>
)

enum class DemoAction { OPEN, SEARCH, NAVIGATE, REMOVE_ITEM, MOVE_ITEM, REBIND_WIDGET, RENAME_WORKSPACE, DELETE_WORKSPACE }
enum class DemoActionPolicy {
    ALLOW, EXPLAIN_LOCK;
    companion object {
        fun forAction(action: DemoAction): DemoActionPolicy = when (action) {
            DemoAction.OPEN, DemoAction.SEARCH, DemoAction.NAVIGATE -> ALLOW
            else -> EXPLAIN_LOCK
        }
    }
}

object DemoCatalog {
    const val WORKSPACE_ID = "__elysium_demo__"
    const val WORKSPACE_NAME = "Demo Showcase"

    fun current(): DemoShowcase {
        val apps = listOf(
            DemoApp("halo", "T.M. Wrath", "7", 0xFF8B5CF6, "demo_icon_tm_wrath"),
            DemoApp("meridian", "Elysium Home", "E", 0xFF22C55E, "demo_icon_elysium_home"),
            DemoApp("pulse", "Sound Boost", "◉", 0xFFEF476F),
            DemoApp("orbit", "Orbit", "◎", 0xFF38BDF8),
            DemoApp("canvas", "Raven Writer", "✦", 0xFFF59E0B, "demo_icon_raven_writer"),
            DemoApp("notion", "Notionary", "N", 0xFF64748B),
            DemoApp("tempo", "Tempo", "◷", 0xFF06B6D4),
            DemoApp("arc", "Arc Camera", "◫", 0xFFF97316),
            DemoApp("echo", "edenAudio", "♫", 0xFFEC4899, "demo_icon_eden_audio"),
            DemoApp("lumen", "Lumen Photos", "◇", 0xFFA855F7),
            DemoApp("reel", "Reel Cinema", "▶", 0xFFE11D48),
            DemoApp("atlas", "Atlas Files", "▤", 0xFF14B8A6),
            DemoApp("mint", "Mint Wallet", "$", 0xFF10B981),
            DemoApp("relay", "Relay Chat", "▰", 0xFF3B82F6),
            DemoApp("haven", "Haven Home", "⌂", 0xFF84CC16),
            DemoApp("spark", "Spark Notes", "✎", 0xFFFBBF24),
            DemoApp("drift", "EvoKB", "K", 0xFF60A5FA, "demo_icon_evokb"),
            DemoApp("nova", "Nova Browser", "◌", 0xFF6366F1)
        )
        fun app(id: String) = "app:demo.elysium/$id"
        val folders = listOf(
            DemoFolder("connect", "T.M. Wrath", listOf(app("halo"), app("meridian"), app("pulse"), app("canvas"), app("echo"), app("drift"))),
            DemoFolder("create", "Create", listOf(app("canvas"), app("arc"), app("spark"), app("lumen"))),
            DemoFolder("media", "Media", listOf(app("echo"), app("reel"), app("lumen"))),
            DemoFolder("daily", "Daily", listOf(app("tempo"), app("mint"), app("haven"), app("drift"), app("atlas")))
        )
        return DemoShowcase(
            version = 6,
            cityName = "Eden",
            dockEnabled = true,
            sidebladeEnabled = true,
            wallpaper = DemoWallpaper(
                title = "System wallpaper",
                homeUri = "",
                lockUri = ""
            ),
            apps = apps,
            folders = folders,
            homeItems = listOf(
                DemoHomeItem("home-connect", "folder:connect", 0, 4),
                DemoHomeItem("home-create", "folder:create", 1, 4),
                DemoHomeItem("home-media", "folder:media", 2, 4),
                DemoHomeItem("home-daily", "folder:daily", 3, 4),
                DemoHomeItem("home-canvas", app("canvas"), 0, 5),
                DemoHomeItem("home-relay", app("relay"), 1, 5),
                DemoHomeItem("home-echo", app("echo"), 2, 5),
                DemoHomeItem("home-nova", app("nova"), 3, 5)
            ),
            dockSlots = listOf(app("halo"), app("meridian"), app("pulse"), null, app("arc"), app("nova")),
            favoriteKeys = listOf(app("halo"), app("meridian"), app("drift"), app("echo"), app("canvas")),
            homeWidgets = listOf(
                DemoWidget("agenda", DemoWidgetKind.AGENDA, 0, 0, 5, 2),
                DemoWidget("weather", DemoWidgetKind.WEATHER, 5, 0, 3, 2)
            ),
            sidebarWidgets = listOf(
                DemoWidget("playing", DemoWidgetKind.NOW_PLAYING, 0, 0, 6, 3),
                DemoWidget("focus", DemoWidgetKind.FOCUS, 0, 4, 6, 3)
            )
        )
    }
}
