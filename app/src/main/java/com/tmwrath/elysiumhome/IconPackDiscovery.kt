package com.tmwrath.elysiumhome

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import java.util.Locale

/**
 * Icon-pack discovery — see docs/ICON_FORGE_MASTER_PLAN.md §3.1.
 *
 * Phase 0 only: this discovers installed icon packs but nothing yet reads the result into
 * rendering. [PackageManagerIconPackQuerySource] is the real, on-device implementation;
 * [IconPackDiscovery.discover] itself is a pure function over [IconPackQuerySource] so its
 * union/de-dup/sort logic is unit-testable without a real [PackageManager].
 */

/** One installed icon-pack candidate, package-manager-agnostic so discovery logic stays unit-testable. */
data class IconPackInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable? = null
)

/** Seam over [PackageManager] icon-pack lookup so [IconPackDiscovery] can be unit tested with canned results. */
interface IconPackQuerySource {
    /** Icon-pack candidates that respond to [action] (one of [IconPackDiscovery.ICON_PACK_INTENT_ACTIONS]). */
    fun queryForAction(action: String): List<IconPackInfo>
}

/** Real [IconPackQuerySource] backed by [PackageManager.queryIntentActivities]. */
class PackageManagerIconPackQuerySource(private val packageManager: PackageManager) : IconPackQuerySource {
    override fun queryForAction(action: String): List<IconPackInfo> {
        val resolves = runCatching { packageManager.queryIntentActivities(Intent(action), 0) }.getOrDefault(emptyList())
        return resolves.mapNotNull { info ->
            val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = runCatching { info.loadLabel(packageManager).toString() }.getOrDefault(packageName)
            val icon = runCatching { info.loadIcon(packageManager) }.getOrNull()
            IconPackInfo(packageName, label, icon)
        }
    }
}

/**
 * Standard icon-pack discovery intent actions honored by Nova/ADW/Apex/GO/Lawnchair-style icon
 * packs. Discovery unions results across all of them, de-duplicated by package name. Declaring
 * these in `AndroidManifest.xml`'s `<queries>` (required for package visibility on API 30+) is
 * Phase 1, not this slice — see docs/ICON_FORGE_MASTER_PLAN.md §3.2.
 */
object IconPackDiscovery {
    val ICON_PACK_INTENT_ACTIONS: List<String> = listOf(
        "com.novalauncher.THEME",
        "com.anddoes.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "org.adw.launcher.THEMES",
        "org.adw.launcher.icons.ACTION_PICK_ICON",
        "com.fede.launcher.THEME_ICONPACK",
        "com.dlto.atom.launcher.THEME"
    )

    /** Installed icon packs, unioned across all known conventions, de-duplicated by package, sorted by label. */
    fun discover(source: IconPackQuerySource): List<IconPackInfo> {
        val byPackage = LinkedHashMap<String, IconPackInfo>()
        ICON_PACK_INTENT_ACTIONS.forEach { action ->
            source.queryForAction(action).forEach { candidate -> byPackage.putIfAbsent(candidate.packageName, candidate) }
        }
        return byPackage.values.sortedBy { it.label.lowercase(Locale.US) }
    }

    /**
     * The launcher's own built-in pack entry (docs/ICON_FORGE_MASTER_PLAN.md §3.1): resolves
     * through [appPackageName]'s own resources via the same [IconPackResolver]/[resolveAppIcon]
     * path as any discovered pack. Never returned by [discover] — this app doesn't advertise
     * itself as an icon pack via manifest or intent — so callers add it to the row list themselves.
     */
    fun bundledPack(appPackageName: String): IconPackInfo {
        BundledIconPackRefs.touch()
        return IconPackInfo(appPackageName, "Elysium Icons")
    }
}
