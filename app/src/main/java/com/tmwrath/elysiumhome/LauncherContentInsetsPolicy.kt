package com.tmwrath.elysiumhome

data class LauncherContentPadding(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

object LauncherContentInsetsPolicy {
    fun resolve(
        isHomeSurface: Boolean,
        baseLeft: Int,
        baseTop: Int,
        baseRight: Int,
        baseBottom: Int,
        safeLeft: Int,
        safeTop: Int,
        safeRight: Int,
        safeBottom: Int,
    ): LauncherContentPadding = LauncherContentPadding(
        left = baseLeft + if (isHomeSurface) 0 else safeLeft,
        top = baseTop + safeTop,
        right = baseRight + if (isHomeSurface) 0 else safeRight,
        bottom = baseBottom + safeBottom,
    )
}
