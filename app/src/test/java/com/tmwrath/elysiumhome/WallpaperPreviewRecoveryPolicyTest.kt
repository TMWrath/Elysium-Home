package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPreviewRecoveryPolicyTest {
    @Test
    fun activePreviewWithPendingResultIsKept() {
        // The launcher still expects the preview's result: a later successful Apply must be
        // allowed to run its target-aware commit, so the transaction is not stale.
        assertFalse(
            WallpaperPreviewRecoveryPolicy.shouldDiscardStalePreview(
                previewActive = true,
                previewResultPending = true
            )
        )
    }

    @Test
    fun activePreviewWithoutPendingResultIsStale() {
        // Process death or an abandoned preview: no result can ever arrive for this transaction.
        assertTrue(
            WallpaperPreviewRecoveryPolicy.shouldDiscardStalePreview(
                previewActive = true,
                previewResultPending = false
            )
        )
    }

    @Test
    fun inactivePreviewLeavesNothingToDiscard() {
        assertFalse(
            WallpaperPreviewRecoveryPolicy.shouldDiscardStalePreview(
                previewActive = false,
                previewResultPending = false
            )
        )
        assertFalse(
            WallpaperPreviewRecoveryPolicy.shouldDiscardStalePreview(
                previewActive = false,
                previewResultPending = true
            )
        )
    }

    @Test
    fun interruptedPreviewStateIsFullyDiscarded() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("wallpaper_uri", "content://committed").commit()
        WallpaperPreviewTransaction.begin(prefs)
        WallpaperPreviewPreferences(prefs).edit()
            .putString("wallpaper_uri", "content://pending")
            .putInt("wallpaper_zoom_percent", 140)
            .commit()

        val stale = WallpaperPreviewRecoveryPolicy.shouldDiscardStalePreview(
            previewActive = prefs.getBoolean(WallpaperPreviewTransaction.ACTIVE_KEY, false),
            previewResultPending = false
        )
        assertTrue(stale)
        WallpaperPreviewTransaction.discard(prefs)

        assertFalse(prefs.getBoolean(WallpaperPreviewTransaction.ACTIVE_KEY, false))
        assertFalse(prefs.contains(WallpaperPreviewTransaction.previewKey("wallpaper_uri")))
        assertFalse(prefs.contains(WallpaperPreviewTransaction.previewKey("wallpaper_zoom_percent")))
        assertEquals("content://committed", prefs.getString("wallpaper_uri", null))
    }

    @Test
    fun keptPreviewCanStillCommitAfterApply() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("wallpaper_uri", "content://committed").commit()
        WallpaperPreviewTransaction.begin(prefs)
        WallpaperPreviewPreferences(prefs).edit()
            .putString("wallpaper_uri", "content://pending")
            .commit()

        // Result still pending (same process): recovery must not discard, and the later Apply
        // must still route the pending image through the target-aware commit.
        assertFalse(
            WallpaperPreviewRecoveryPolicy.shouldDiscardStalePreview(
                previewActive = prefs.getBoolean(WallpaperPreviewTransaction.ACTIVE_KEY, false),
                previewResultPending = true
            )
        )
        WallpaperPreviewTransaction.commit(prefs, WallpaperTargetPolicy.ApplyTarget.HOME)

        assertEquals("content://pending", prefs.getString("wallpaper_uri", null))
        assertFalse(prefs.getBoolean(WallpaperPreviewTransaction.ACTIVE_KEY, false))
    }
}
