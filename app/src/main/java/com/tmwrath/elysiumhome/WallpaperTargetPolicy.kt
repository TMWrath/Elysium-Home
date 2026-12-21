package com.tmwrath.elysiumhome

/**
 * Android-free policy for independent Home/Lock live-wallpaper rendering.
 *
 * Every installed engine shares the same preferences, so keyguard state alone cannot keep Home and
 * Lock artwork distinct: two engines can be alive at once and both would flip together. Modern
 * Android instead tells each engine which surface it serves via
 * [android.service.wallpaper.WallpaperService.Engine.getWallpaperFlags]; that target identity is
 * what selects the persisted source here.
 *
 * Android's picker (Home / Lock / Both) does not report the chosen target in the preview result
 * intent — there is no supported extra for it. The reliable post-apply evidence is
 * [android.app.WallpaperManager.getWallpaperId]: every successful set assigns a fresh id per flag,
 * and FLAG_LOCK reports -1 while no separate lock wallpaper exists. Diffing ids captured before the
 * picker launch against ids after RESULT_OK therefore identifies the applied target without
 * inventing intent extras.
 */
object WallpaperTargetPolicy {
    /** Mirrors [android.app.WallpaperManager.FLAG_SYSTEM]; kept local so the policy stays JVM-testable. */
    const val FLAG_SYSTEM = 1

    /** Mirrors [android.app.WallpaperManager.FLAG_LOCK]; kept local so the policy stays JVM-testable. */
    const val FLAG_LOCK = 2

    /** Persisted Home/System source (pre-existing key, kept for compatibility). */
    const val HOME_URI_KEY = "wallpaper_uri"

    /** Persisted explicit Lock source. Absent means Lock falls back to Home. */
    const val LOCK_URI_KEY = "wallpaper_lock_uri"

    /** Persisted E.373 paired lock artwork, shown by lock state on a shared engine. */
    const val SPECIAL_LOCKED_URI_KEY = "wallpaper_special_locked_uri"

    /** Which target(s) received the pending selection when the user tapped Apply. */
    enum class ApplyTarget { HOME, LOCK, BOTH }

    /**
     * Source an installed engine with [engineFlags] should render.
     * - FLAG_SYSTEM only: always Home.
     * - FLAG_LOCK only: explicit Lock, then paired E.373 lock artwork, then Home. The lock surface
     *   always exists here, so the paired Off artwork is correct without consulting keyguard state.
     * - FLAG_SYSTEM|FLAG_LOCK (one engine serves both surfaces): existing paired behavior keyed off
     *   [deviceLocked], with the explicit Lock source ahead of Home.
     */
    fun sourceUriForEngine(
        engineFlags: Int,
        deviceLocked: Boolean,
        homeUri: String?,
        lockUri: String?,
        specialLockedUri: String?
    ): String? {
        val servesLock = engineFlags and FLAG_LOCK != 0
        val servesSystem = engineFlags and FLAG_SYSTEM != 0
        return when {
            servesLock && servesSystem ->
                if (deviceLocked) specialLockedUri ?: lockUri ?: homeUri else homeUri
            servesLock -> lockUri ?: specialLockedUri ?: homeUri
            else -> homeUri
        }
    }

    /** Color Match controls launcher theme colors, so Lock artwork must never drive it. */
    fun mayDriveLauncherColors(sourceUri: String?, homeUri: String?): Boolean =
        !sourceUri.isNullOrBlank() && sourceUri == homeUri

    /** Lock-only Apply may persist lock wallpaper state, but never its preview-derived palette. */
    fun shouldCommitPreviewKey(key: String, target: ApplyTarget): Boolean =
        target != ApplyTarget.LOCK || (key != "theme_accent" && key != "theme_surface")

    /**
     * Infers the picker's Apply target from wallpaper ids captured before launch ([baseSystemId],
     * [baseLockId]) and after RESULT_OK ([systemId], [lockId]). When no id moved (no usable
     * evidence), fall back to BOTH, which is the historical commit-everything behavior.
     */
    fun resolveApplyTarget(baseSystemId: Int, baseLockId: Int, systemId: Int, lockId: Int): ApplyTarget {
        val systemChanged = systemId != baseSystemId
        val lockChanged = lockId != baseLockId
        return when {
            systemChanged && !lockChanged -> ApplyTarget.HOME
            lockChanged && !systemChanged -> ApplyTarget.LOCK
            else -> ApplyTarget.BOTH
        }
    }
}
