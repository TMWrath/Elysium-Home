package com.tmwrath.elysiumhome

import com.tmwrath.elysiumhome.workspaces.WorkspaceKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Android-free policy for independent Home/Lock live-wallpaper rendering.
 * Engine target identity (FLAG_SYSTEM / FLAG_LOCK) decides which persisted source an installed
 * engine renders; keyguard state only matters for a shared SYSTEM|LOCK engine.
 */
class WallpaperTargetPolicyTest {
    private val home = "content://wallpaper/home"
    private val lock = "content://wallpaper/lock"
    private val pairedOff = "android.resource://com.tmwrath.elysiumhome/drawable/wallpaper_wrath_e373_off"

    @Test
    fun onlyHomeArtworkMayDriveLauncherColorMatch() {
        assertEquals(true, WallpaperTargetPolicy.mayDriveLauncherColors(home, home))
        assertEquals(false, WallpaperTargetPolicy.mayDriveLauncherColors(lock, home))
        assertEquals(false, WallpaperTargetPolicy.mayDriveLauncherColors(pairedOff, home))
        assertEquals(false, WallpaperTargetPolicy.mayDriveLauncherColors(null, home))
    }

    @Test
    fun lockOnlyApplyRejectsPreviewPaletteButKeepsColorMatchSetting() {
        val lock = WallpaperTargetPolicy.ApplyTarget.LOCK
        assertEquals(false, WallpaperTargetPolicy.shouldCommitPreviewKey("theme_accent", lock))
        assertEquals(false, WallpaperTargetPolicy.shouldCommitPreviewKey("theme_surface", lock))
        assertEquals(true, WallpaperTargetPolicy.shouldCommitPreviewKey("wallpaper_color_match", lock))
        assertEquals(true, WallpaperTargetPolicy.shouldCommitPreviewKey("wallpaper_uri", lock))
        assertEquals(true, WallpaperTargetPolicy.shouldCommitPreviewKey("theme_accent", WallpaperTargetPolicy.ApplyTarget.HOME))
        assertEquals(true, WallpaperTargetPolicy.shouldCommitPreviewKey("theme_surface", WallpaperTargetPolicy.ApplyTarget.BOTH))
    }

    @Test
    fun lockWallpaperSourceIsOwnedByTheActiveWorkspace() {
        assertEquals(true, WorkspaceKeys.owns(WallpaperTargetPolicy.LOCK_URI_KEY))
    }

    // ----- Engine source selection -----

    @Test
    fun systemEngineAlwaysRendersHomeSource() {
        assertEquals(
            home,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_SYSTEM,
                deviceLocked = true,
                homeUri = home,
                lockUri = lock,
                specialLockedUri = pairedOff
            )
        )
    }

    @Test
    fun lockEngineRendersExplicitLockSource() {
        assertEquals(
            lock,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_LOCK,
                deviceLocked = false,
                homeUri = home,
                lockUri = lock,
                specialLockedUri = null
            )
        )
    }

    @Test
    fun lockEngineFallsBackToHomeWhenNoExplicitLockSource() {
        assertEquals(
            home,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_LOCK,
                deviceLocked = false,
                homeUri = home,
                lockUri = null,
                specialLockedUri = null
            )
        )
    }

    @Test
    fun lockEngineRendersPairedLockArtworkWhenNoExplicitLockSource() {
        // E.373 pair on a separate-engine device: the lock surface always shows the Off artwork.
        assertEquals(
            pairedOff,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_LOCK,
                deviceLocked = false,
                homeUri = home,
                lockUri = null,
                specialLockedUri = pairedOff
            )
        )
    }

    @Test
    fun lockEnginePrefersExplicitLockSourceOverPairedArtwork() {
        assertEquals(
            lock,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_LOCK,
                deviceLocked = false,
                homeUri = home,
                lockUri = lock,
                specialLockedUri = pairedOff
            )
        )
    }

    @Test
    fun sharedEngineUnlockedRendersHomeSource() {
        assertEquals(
            home,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_SYSTEM or WallpaperTargetPolicy.FLAG_LOCK,
                deviceLocked = false,
                homeUri = home,
                lockUri = lock,
                specialLockedUri = pairedOff
            )
        )
    }

    @Test
    fun sharedEngineLockedKeepsPairedLockArtworkBehavior() {
        // Existing E.373 keyguard-driven behavior on one engine representing both surfaces.
        assertEquals(
            pairedOff,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_SYSTEM or WallpaperTargetPolicy.FLAG_LOCK,
                deviceLocked = true,
                homeUri = home,
                lockUri = null,
                specialLockedUri = pairedOff
            )
        )
    }

    @Test
    fun sharedEngineLockedFallsBackToExplicitLockSource() {
        assertEquals(
            lock,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_SYSTEM or WallpaperTargetPolicy.FLAG_LOCK,
                deviceLocked = true,
                homeUri = home,
                lockUri = lock,
                specialLockedUri = null
            )
        )
    }

    @Test
    fun sharedEngineLockedFallsBackToHomeWhenNoLockSourceExists() {
        assertEquals(
            home,
            WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags = WallpaperTargetPolicy.FLAG_SYSTEM or WallpaperTargetPolicy.FLAG_LOCK,
                deviceLocked = true,
                homeUri = home,
                lockUri = null,
                specialLockedUri = null
            )
        )
    }

    // ----- Apply-target inference from wallpaper-id evidence -----

    @Test
    fun applyTargetIsHomeWhenOnlySystemWallpaperIdChanged() {
        assertEquals(
            WallpaperTargetPolicy.ApplyTarget.HOME,
            WallpaperTargetPolicy.resolveApplyTarget(
                baseSystemId = 41, baseLockId = -1,
                systemId = 42, lockId = -1
            )
        )
    }

    @Test
    fun applyTargetIsLockWhenOnlyLockWallpaperIdChanged() {
        assertEquals(
            WallpaperTargetPolicy.ApplyTarget.LOCK,
            WallpaperTargetPolicy.resolveApplyTarget(
                baseSystemId = 41, baseLockId = -1,
                systemId = 41, lockId = 42
            )
        )
    }

    @Test
    fun applyTargetIsBothWhenBothWallpaperIdsChanged() {
        assertEquals(
            WallpaperTargetPolicy.ApplyTarget.BOTH,
            WallpaperTargetPolicy.resolveApplyTarget(
                baseSystemId = 41, baseLockId = 40,
                systemId = 42, lockId = 43
            )
        )
    }

    @Test
    fun applyTargetDefaultsToBothWithoutIdEvidence() {
        // No observable change (legacy fallback): keep the historical commit-everything behavior.
        assertEquals(
            WallpaperTargetPolicy.ApplyTarget.BOTH,
            WallpaperTargetPolicy.resolveApplyTarget(
                baseSystemId = 41, baseLockId = 40,
                systemId = 41, lockId = 40
            )
        )
    }

    // ----- Target-aware preview commit routing -----

    private fun pendingSelection(prefs: FakeSharedPreferences, uri: String) {
        WallpaperPreviewTransaction.begin(prefs)
        WallpaperPreviewPreferences(prefs).edit()
            .putString("wallpaper_uri", uri)
            .putString("wallpaper_source_kind", "device")
            .apply()
    }

    @Test
    fun lockCommitRoutesPendingImageToLockAndPreservesUntouchedHome() {
        val prefs = FakeSharedPreferences()
        prefs.edit()
            .putString("wallpaper_uri", home)
            .putString("wallpaper_lock_uri", lock)
            .putString("wallpaper_source_kind", "built_in_preset")
            .apply()
        pendingSelection(prefs, "content://wallpaper/new")

        WallpaperPreviewTransaction.commit(prefs, WallpaperTargetPolicy.ApplyTarget.LOCK)

        assertEquals(home, prefs.getString("wallpaper_uri", null))
        assertEquals("built_in_preset", prefs.getString("wallpaper_source_kind", null))
        assertEquals("content://wallpaper/new", prefs.getString("wallpaper_lock_uri", null))
    }

    @Test
    fun homeCommitPreservesUntouchedLockSource() {
        val prefs = FakeSharedPreferences()
        prefs.edit()
            .putString("wallpaper_uri", home)
            .putString("wallpaper_lock_uri", lock)
            .apply()
        pendingSelection(prefs, "content://wallpaper/new")

        WallpaperPreviewTransaction.commit(prefs, WallpaperTargetPolicy.ApplyTarget.HOME)

        assertEquals("content://wallpaper/new", prefs.getString("wallpaper_uri", null))
        assertEquals(lock, prefs.getString("wallpaper_lock_uri", null))
    }

    @Test
    fun bothCommitAppliesImageToHomeAndClearsExplicitLockSource() {
        val prefs = FakeSharedPreferences()
        prefs.edit()
            .putString("wallpaper_uri", home)
            .putString("wallpaper_lock_uri", lock)
            .apply()
        pendingSelection(prefs, "content://wallpaper/new")

        WallpaperPreviewTransaction.commit(prefs, WallpaperTargetPolicy.ApplyTarget.BOTH)

        assertEquals("content://wallpaper/new", prefs.getString("wallpaper_uri", null))
        // Lock falls back to Home, so both surfaces show the newly applied image.
        assertFalse(prefs.contains("wallpaper_lock_uri"))
    }

    @Test
    fun bothCommitKeepsExplicitLockSourceWhenImageDidNotChange() {
        val prefs = FakeSharedPreferences()
        prefs.edit()
            .putString("wallpaper_uri", home)
            .putString("wallpaper_lock_uri", lock)
            .apply()
        WallpaperPreviewTransaction.begin(prefs)
        // Preview session that only tweaks framing, never picks a new image.
        WallpaperPreviewPreferences(prefs).edit().putInt("wallpaper_zoom_percent", 140).apply()

        WallpaperPreviewTransaction.commit(prefs, WallpaperTargetPolicy.ApplyTarget.BOTH)

        assertEquals(home, prefs.getString("wallpaper_uri", null))
        assertEquals(lock, prefs.getString("wallpaper_lock_uri", null))
        assertEquals(140, prefs.getInt("wallpaper_zoom_percent", 100))
    }

    @Test
    fun legacyCommitDefaultsToBothTargets() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("wallpaper_lock_uri", lock).apply()
        pendingSelection(prefs, "content://wallpaper/new")

        WallpaperPreviewTransaction.commit(prefs)

        assertEquals("content://wallpaper/new", prefs.getString("wallpaper_uri", null))
        assertFalse(prefs.contains("wallpaper_lock_uri"))
    }
}
