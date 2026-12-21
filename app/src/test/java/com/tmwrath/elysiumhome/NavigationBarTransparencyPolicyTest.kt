package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationBarTransparencyPolicyTest {

    @Test
    fun alwaysRequestsATransparentBar() {
        assertEquals(
            0x00000000,
            NavigationBarTransparencyPolicy.spec(backgroundColor = 0xFF202020.toInt()).color
        )
        assertEquals(
            0x00000000,
            NavigationBarTransparencyPolicy.spec(backgroundColor = null).color
        )
    }

    @Test
    fun alwaysRequestsContrastEnforcementDisabled() {
        assertFalse(
            NavigationBarTransparencyPolicy.spec(backgroundColor = 0xFF202020.toInt()).contrastEnforced
        )
        assertFalse(
            NavigationBarTransparencyPolicy.spec(backgroundColor = null).contrastEnforced
        )
    }

    @Test
    fun darkBackgroundKeepsLightIcons() {
        assertTrue(
            NavigationBarTransparencyPolicy.spec(backgroundColor = 0xFF101010.toInt()).lightIcons
        )
    }

    @Test
    fun lightBackgroundSwitchesToDarkIcons() {
        assertFalse(
            NavigationBarTransparencyPolicy.spec(backgroundColor = 0xFFEEEEEE.toInt()).lightIcons
        )
    }

    @Test
    fun missingBackgroundColorAssumesElysiumDarkSurface() {
        // Fallback matches the launcher default surface (0xFF121212) → light icons.
        assertTrue(NavigationBarTransparencyPolicy.spec(backgroundColor = null).lightIcons)
        assertTrue(
            NavigationBarTransparencyPolicy.spec(
                backgroundColor = NavigationBarTransparencyPolicy.FALLBACK_BACKGROUND_COLOR
            ).lightIcons
        )
    }

    @Test
    fun luminanceThresholdTreatsMidGrayAsDark() {
        assertTrue(NavigationBarTransparencyPolicy.isLight(0xFFFFFFFF.toInt()))
        assertFalse(NavigationBarTransparencyPolicy.isLight(0xFF000000.toInt()))
        assertFalse(NavigationBarTransparencyPolicy.isLight(0xFF808080.toInt()))
    }
}
