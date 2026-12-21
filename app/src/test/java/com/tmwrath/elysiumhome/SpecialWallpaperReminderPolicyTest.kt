package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecialWallpaperReminderPolicyTest {
    @Test
    fun `shows when a separate lock wallpaper is not Elysium`() {
        assertTrue(SpecialWallpaperReminderPolicy.shouldShow(
            systemUsesElysium = true,
            lockWallpaperComponentPresent = true,
            lockUsesElysium = false,
            suppressed = false
        ))
    }

    @Test
    fun `does not show when lock inherits Elysium system wallpaper`() {
        assertFalse(SpecialWallpaperReminderPolicy.shouldShow(
            systemUsesElysium = true,
            lockWallpaperComponentPresent = false,
            lockUsesElysium = false,
            suppressed = false
        ))
    }

    @Test
    fun `does not show when both explicit targets use Elysium`() {
        assertFalse(SpecialWallpaperReminderPolicy.shouldShow(
            systemUsesElysium = true,
            lockWallpaperComponentPresent = true,
            lockUsesElysium = true,
            suppressed = false
        ))
    }

    @Test
    fun `does not show after user disables reminders`() {
        assertFalse(SpecialWallpaperReminderPolicy.shouldShow(
            systemUsesElysium = false,
            lockWallpaperComponentPresent = false,
            lockUsesElysium = false,
            suppressed = true
        ))
    }
}
