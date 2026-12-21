package com.tmwrath.elysiumhome

object AboutContent {
    fun productDescription(versionName: String): String =
        "Elysium Home is a wallpaper-first Android launcher built around clean space, direct gestures, and deep personalization. Keep your artwork visible while Sideblade, the Widget Sidebar, workspaces, folders, themes, and imported fonts stay within reach when you need them.\n\nVersion $versionName"

    const val creditsIntroduction =
        "Elysium Home is built with open platforms and libraries, used under their respective licenses. Tap any entry to visit its official site."

    const val platformCreditSummary =
        "Google · launcher/home, widgets, app discovery, and system integration APIs"

    const val ownershipStatement =
        "Elysium Home is an original T.M. Wrath product. Its application code, interface, layouts, bundled artwork, and themes are original work except for the open platforms and libraries credited above."

    fun visibleCopy(versionName: String): List<String> = listOf(
        productDescription(versionName),
        creditsIntroduction,
        platformCreditSummary,
        ownershipStatement
    )
}
