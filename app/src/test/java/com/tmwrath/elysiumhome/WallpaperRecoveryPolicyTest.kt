package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperRecoveryPolicyTest {
    @Test fun `package without an update since install is a fresh install`() {
        assertFalse(WallpaperRecoveryPolicy.packageHasUpdatedSinceInstall(firstInstallTimeMs = 1000L, lastUpdateTimeMs = 1000L))
    }

    @Test fun `package replaced after install counts as updated`() {
        assertTrue(WallpaperRecoveryPolicy.packageHasUpdatedSinceInstall(firstInstallTimeMs = 1000L, lastUpdateTimeMs = 2000L))
    }

    @Test fun `fresh install never offers live wallpaper restore`() {
        // Fresh installs ship a seeded wallpaper selection with no live binding; that state is
        // indistinguishable from "update cleared the binding" without the update signal.
        assertFalse(
            WallpaperRecoveryPolicy.shouldOfferLiveRestore(
                liveBindingActive = false,
                packageUpdated = false,
                externalWallpaperChosen = false,
                hasStoredSelection = true,
            )
        )
    }

    @Test fun `post-update missing engine with a stored selection offers restore`() {
        assertTrue(
            WallpaperRecoveryPolicy.shouldOfferLiveRestore(
                liveBindingActive = false,
                packageUpdated = true,
                externalWallpaperChosen = false,
                hasStoredSelection = true,
            )
        )
    }

    @Test fun `healthy live binding never offers restore`() {
        assertFalse(
            WallpaperRecoveryPolicy.shouldOfferLiveRestore(
                liveBindingActive = true,
                packageUpdated = true,
                externalWallpaperChosen = false,
                hasStoredSelection = true,
            )
        )
    }

    @Test fun `deliberate external wallpaper choice never offers restore`() {
        assertFalse(
            WallpaperRecoveryPolicy.shouldOfferLiveRestore(
                liveBindingActive = false,
                packageUpdated = true,
                externalWallpaperChosen = true,
                hasStoredSelection = true,
            )
        )
    }

    @Test fun `missing selection after update offers nothing`() {
        assertFalse(
            WallpaperRecoveryPolicy.shouldOfferLiveRestore(
                liveBindingActive = false,
                packageUpdated = true,
                externalWallpaperChosen = false,
                hasStoredSelection = false,
            )
        )
    }
}
