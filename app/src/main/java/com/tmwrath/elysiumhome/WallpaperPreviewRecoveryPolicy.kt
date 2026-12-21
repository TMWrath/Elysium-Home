package com.tmwrath.elysiumhome

/**
 * Decides whether a persisted wallpaper-preview transaction is stale.
 *
 * A transaction can only be committed while the launcher still expects the preview's result
 * (the pending flag is set when the preview is launched and cleared when its result arrives).
 * After process death or an abandoned preview no result can ever arrive, so leftover
 * `wallpaper_preview_active` state is stale and must be discarded. While a result is still
 * pending the transaction must survive untouched, or a successful Apply would lose its
 * target-aware commit.
 */
object WallpaperPreviewRecoveryPolicy {
    fun shouldDiscardStalePreview(previewActive: Boolean, previewResultPending: Boolean): Boolean =
        previewActive && !previewResultPending
}
