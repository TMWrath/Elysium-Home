package com.tmwrath.elysiumhome

object SpecialWallpaperReminderPolicy {
    fun shouldShow(
        systemUsesElysium: Boolean,
        lockWallpaperComponentPresent: Boolean,
        lockUsesElysium: Boolean,
        suppressed: Boolean
    ): Boolean {
        val lockUsesSystemWallpaper = !lockWallpaperComponentPresent
        return !suppressed && !(systemUsesElysium && (lockUsesSystemWallpaper || lockUsesElysium))
    }
}
