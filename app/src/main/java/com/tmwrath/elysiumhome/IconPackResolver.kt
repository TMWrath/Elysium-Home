package com.tmwrath.elysiumhome

import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Xml

/**
 * Exact `ComponentName` → icon-pack drawable lookup for one selected pack — the Phase 1/2 resolver
 * seam from docs/ICON_FORGE_MASTER_PLAN.md §4.2/§6. In this slice only the Theme > Icons preview
 * calls it (through `MainActivity.resolveAppIcon`), but it is written as the exact hook Phase 2
 * wires into `loadApps()`: no Activity state, safe to call from `loadApps()`'s background thread,
 * and every failure degrades to a null (= miss → stock icon), never a crash.
 *
 * The pack's [Resources] is fetched once at [load] time (not per icon); [resolve] loads a fresh
 * [Drawable] instance per call — only the name→id mapping is shared — so callers can set bounds
 * freely without corrupting other surfaces (the shared-instance hazard §6 warns about).
 */
class IconPackResolver(
    val packPackageName: String,
    private val packResources: Resources,
    val appFilter: IconPackAppFilter
) {
    fun hasEntryFor(component: ComponentName): Boolean = appFilter.hasEntryFor(component.flattenToString())

    /** The pack's drawable for exactly this component, or null on any miss or failure. */
    fun resolve(component: ComponentName): Drawable? = runCatching {
        val drawableName = appFilter.componentToDrawable[component.flattenToString()] ?: return null
        val id = packResources.getIdentifier(drawableName, "drawable", packPackageName)
        if (id == 0) return null
        packResources.getDrawable(id, null)
    }.getOrNull()

    companion object {
        /**
         * Loads a pack's resources and parses its appfilter. Returns null only if the pack itself
         * is unavailable (uninstalled between discovery and use); a pack with a missing or
         * unparseable appfilter yields a resolver over [IconPackAppFilter.EMPTY] — "0 matches,
         * never a crash" (plan §10). Parsing can be slow for huge packs; call off the main thread.
         */
        fun load(packageManager: PackageManager, packPackageName: String): IconPackResolver? = runCatching {
            val res = packageManager.getResourcesForApplication(packPackageName)
            IconPackResolver(packPackageName, res, loadAppFilter(res, packPackageName))
        }.getOrNull()

        /**
         * Packs ship `appfilter.xml` two ways (plan §3.1): compiled into `res/xml/` (binary XML,
         * only readable via [Resources.getXml]) or as a plain-text `assets/` file. Try res/xml
         * first, fall back to assets; both feed the same [IconPackAppFilterParser].
         */
        private fun loadAppFilter(res: Resources, packPackageName: String): IconPackAppFilter {
            val xmlId = runCatching { res.getIdentifier("appfilter", "xml", packPackageName) }.getOrDefault(0)
            if (xmlId != 0) {
                val parser = runCatching { res.getXml(xmlId) }.getOrNull()
                if (parser != null) {
                    try {
                        return IconPackAppFilterParser.parse(parser)
                    } finally {
                        parser.close()
                    }
                }
            }
            return runCatching {
                res.assets.open("appfilter.xml").use { stream ->
                    val parser = Xml.newPullParser()
                    parser.setInput(stream, null)
                    IconPackAppFilterParser.parse(parser)
                }
            }.getOrDefault(IconPackAppFilter.EMPTY)
        }
    }
}
