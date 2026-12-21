package com.tmwrath.elysiumhome

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherRotationPolicyTest {
    @Test
    fun eachModeMapsToItsAndroidOrientationContract() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, LauncherRotationPolicy.orientation(LauncherRotationMode.LOCK_PORTRAIT))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, LauncherRotationPolicy.orientation(LauncherRotationMode.LOCK_LANDSCAPE))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, LauncherRotationPolicy.orientation(LauncherRotationMode.PORTRAIT_AND_LANDSCAPE))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR, LauncherRotationPolicy.orientation(LauncherRotationMode.ALLOW_360))
    }

    @Test
    fun persistedValuesRoundTripAndUnknownValuesUsePortraitAndLandscape() {
        LauncherRotationMode.entries.forEach { mode ->
            assertEquals(mode, LauncherRotationPolicy.fromPersisted(mode.persistedValue, legacyAllow360 = false))
        }
        assertEquals(
            LauncherRotationMode.PORTRAIT_AND_LANDSCAPE,
            LauncherRotationPolicy.fromPersisted("not-a-mode", legacyAllow360 = false)
        )
    }

    @Test
    fun legacy360ToggleMigratesWhenNoDropdownValueExists() {
        assertEquals(
            LauncherRotationMode.ALLOW_360,
            LauncherRotationPolicy.fromPersisted(null, legacyAllow360 = true)
        )
        assertEquals(
            LauncherRotationMode.PORTRAIT_AND_LANDSCAPE,
            LauncherRotationPolicy.fromPersisted(null, legacyAllow360 = false)
        )
    }
}
