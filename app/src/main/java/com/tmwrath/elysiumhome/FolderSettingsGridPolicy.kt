package com.tmwrath.elysiumhome

object FolderSettingsGridPolicy {
    private const val FOUR_COLUMN_MIN_WIDTH_DP = 720

    fun columnsForWidthDp(widthDp: Int): Int =
        if (widthDp >= FOUR_COLUMN_MIN_WIDTH_DP) 4 else 2
}
