package com.tmwrath.elysiumhome

import android.content.pm.ActivityInfo

enum class LauncherRotationMode(
    val persistedValue: String,
    val label: String,
    val summary: String
) {
    LOCK_PORTRAIT("lock_portrait", "Lock portrait", "Always keep the launcher in portrait"),
    LOCK_LANDSCAPE("lock_landscape", "Lock landscape", "Always keep the launcher in landscape"),
    PORTRAIT_AND_LANDSCAPE("portrait_landscape", "Portrait + landscape", "Follow device rotation without upside-down portrait"),
    ALLOW_360("allow_360", "Allow 360° rotation", "Rotate into all four orientations")
}

object LauncherRotationPolicy {
    fun orientation(mode: LauncherRotationMode): Int = when (mode) {
        LauncherRotationMode.LOCK_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        LauncherRotationMode.LOCK_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        LauncherRotationMode.PORTRAIT_AND_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_USER
        LauncherRotationMode.ALLOW_360 -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    }

    fun fromPersisted(value: String?, legacyAllow360: Boolean): LauncherRotationMode {
        return LauncherRotationMode.entries.firstOrNull { it.persistedValue == value }
            ?: if (value == null && legacyAllow360) LauncherRotationMode.ALLOW_360
            else LauncherRotationMode.PORTRAIT_AND_LANDSCAPE
    }
}
