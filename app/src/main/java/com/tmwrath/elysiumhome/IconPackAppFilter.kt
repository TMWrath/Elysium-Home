package com.tmwrath.elysiumhome

import org.xmlpull.v1.XmlPullParser
import java.util.Locale

/**
 * Parsed `appfilter.xml` contents of one icon pack — see docs/ICON_FORGE_MASTER_PLAN.md §3.1.
 *
 * [componentToDrawable] keys are flattened component strings (`pkg/fully.qualified.Class`, the same
 * form [android.content.ComponentName.flattenToString] produces) so lookups from real launcher
 * surfaces are exact-match map hits. [iconBackDrawables]/[iconMaskDrawable]/[iconUponDrawable]/
 * [scaleFactor] are captured but not yet applied to rendering (plan Phase 1: "parsed but not yet
 * applied").
 */
data class IconPackAppFilter(
    val componentToDrawable: Map<String, String> = emptyMap(),
    val iconBackDrawables: List<String> = emptyList(),
    val iconMaskDrawable: String? = null,
    val iconUponDrawable: String? = null,
    val scaleFactor: Float? = null
) {
    fun hasEntryFor(componentKey: String): Boolean = componentToDrawable.containsKey(componentKey)

    companion object {
        val EMPTY = IconPackAppFilter()
    }
}

/**
 * Defensive `appfilter.xml` parser (plan §10 risk table): pack authors ship subtly different
 * formats, so a malformed item is skipped, a malformed document yields whatever parsed before the
 * failure, and nothing here ever throws. Pure function over [XmlPullParser] so the same code path
 * serves both real loading routes — compiled `res/xml` binary XML ([android.content.res.XmlResourceParser])
 * and a plain-text `assets/appfilter.xml` stream — and JVM unit tests (kxml2 over a StringReader).
 */
object IconPackAppFilterParser {

    fun parse(parser: XmlPullParser): IconPackAppFilter {
        val components = LinkedHashMap<String, String>()
        val iconBacks = mutableListOf<String>()
        var mask: String? = null
        var upon: String? = null
        var scale: Float? = null
        runCatching {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    // Per-tag runCatching: one bad element must never abort the rest of the file.
                    runCatching {
                        when (parser.name?.lowercase(Locale.US)) {
                            "item" -> {
                                val key = componentKeyFrom(parser.getAttributeValue(null, "component"))
                                val drawable = parser.getAttributeValue(null, "drawable")?.trim()
                                if (key != null && !drawable.isNullOrEmpty()) {
                                    // First entry wins on duplicates, mirroring IconPackDiscovery's putIfAbsent.
                                    components.putIfAbsent(key, drawable)
                                }
                            }
                            "iconback" -> iconBacks.addAll(imgAttributes(parser))
                            "iconmask" -> if (mask == null) mask = imgAttributes(parser).firstOrNull()
                            "iconupon" -> if (upon == null) upon = imgAttributes(parser).firstOrNull()
                            "scale" -> if (scale == null) {
                                scale = parser.getAttributeValue(null, "factor")?.trim()?.toFloatOrNull()
                            }
                            // <calendar> and any unknown tags are intentionally ignored (plan §3.1).
                        }
                    }
                }
                event = parser.next()
            }
        } // Malformed XML mid-document: keep everything parsed so far rather than failing the pack.
        return IconPackAppFilter(components, iconBacks.toList(), mask, upon, scale)
    }

    /**
     * Normalizes an appfilter `component` attribute — usually `ComponentInfo{pkg/cls}`, sometimes a
     * bare `pkg/cls` — to the flattened `pkg/fully.qualified.Class` key form, expanding relative
     * class names (`pkg/.Cls`) the way [android.content.ComponentName.unflattenFromString] does.
     * Kept as pure string work (no [android.content.ComponentName]) so JVM tests can exercise it.
     * Returns null for anything that can't yield a valid component key.
     */
    fun componentKeyFrom(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val inner = if (trimmed.startsWith("ComponentInfo{") && trimmed.endsWith("}")) {
            trimmed.substring("ComponentInfo{".length, trimmed.length - 1)
        } else trimmed
        val slash = inner.indexOf('/')
        if (slash <= 0 || slash == inner.length - 1) return null
        val pkg = inner.substring(0, slash).trim()
        var cls = inner.substring(slash + 1).trim()
        if (pkg.isEmpty() || cls.isEmpty()) return null
        if (cls.startsWith(".")) cls = pkg + cls
        return "$pkg/$cls"
    }

    /** All non-blank `img*` attribute values on the current tag (`iconback` may carry img1..imgN). */
    private fun imgAttributes(parser: XmlPullParser): List<String> =
        (0 until parser.attributeCount).mapNotNull { i ->
            val name = parser.getAttributeName(i) ?: return@mapNotNull null
            if (!name.startsWith("img")) return@mapNotNull null
            parser.getAttributeValue(i)?.trim()?.takeIf { it.isNotEmpty() }
        }
}
