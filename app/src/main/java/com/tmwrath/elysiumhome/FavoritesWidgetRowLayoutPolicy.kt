package com.tmwrath.elysiumhome

enum class FavoritesRowAlignment { START, CENTER }

data class FavoritesRowLayout(
    val fillViewport: Boolean,
    val alignment: FavoritesRowAlignment,
)

object FavoritesWidgetRowLayoutPolicy {
    fun forWidget(): FavoritesRowLayout = FavoritesRowLayout(
        fillViewport = true,
        alignment = FavoritesRowAlignment.CENTER,
    )

    fun forDrawer(): FavoritesRowLayout = FavoritesRowLayout(
        fillViewport = false,
        alignment = FavoritesRowAlignment.START,
    )
}
