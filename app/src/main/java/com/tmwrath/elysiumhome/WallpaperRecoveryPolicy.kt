package com.tmwrath.elysiumhome

/**
 * Decides when "no live binding + stored wallpaper selection" means an update stranded the
 * Elysium engine versus an ordinary fresh install. Fresh installs ship a seeded wallpaper
 * selection (see res/raw/fresh_install_profile.json) yet never had a live binding, so selection
 * alone is not proof of breakage — only a package replace can strand a previously bound engine.
 */
object WallpaperRecoveryPolicy {
    /** True only when the package was actually replaced after its first install. */
    fun packageHasUpdatedSinceInstall(firstInstallTimeMs: Long, lastUpdateTimeMs: Long): Boolean =
        lastUpdateTimeMs > firstInstallTimeMs

    fun shouldOfferLiveRestore(
        liveBindingActive: Boolean,
        packageUpdated: Boolean,
        externalWallpaperChosen: Boolean,
        hasStoredSelection: Boolean,
    ): Boolean = !liveBindingActive && packageUpdated && !externalWallpaperChosen && hasStoredSelection
}
