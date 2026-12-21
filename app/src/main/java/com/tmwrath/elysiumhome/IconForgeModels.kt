package com.tmwrath.elysiumhome

import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Icon Forge data model — see docs/ICON_FORGE_MASTER_PLAN.md.
 *
 * Read by `MainActivity.loadApps()`'s resolution pass (every launcher surface) and the Theme >
 * Icons tab. Follows the same primitives-plus-JSON convention as [FolderStyleConfig]/
 * [FolderStudioStore] so it can be unit-reasoned about without an Activity or a real Android
 * [SharedPreferences] implementation.
 */

/**
 * Product kill-switch for the Icon Forge render mode — the mode only; Icon Pack selection and the
 * dynamic Elysium fallback stay live. While off, the Theme > Icons chip row omits Icon Forge
 * ([IconRenderMode.selectable]) and a still-persisted ICON_FORGE selection degrades to SYSTEM at
 * read time ([IconForgeSettings.effective]) without rewriting the stored blob — flipping this back
 * to true restores both the chip and the user's previous selection.
 */
object IconForgeAvailability {
    const val FORGE_ENABLED = false
}

/** The user-selectable icon source (see plan §4.2). Persisted by [IconForgeSettings.renderMode]. */
enum class IconRenderMode(val key: String, val label: String) {
    SYSTEM("system", "System"),
    ICON_PACK("icon_pack", "Icon Pack"),
    ICON_FORGE("icon_forge", "Icon Forge");

    companion object {
        fun fromKey(key: String?): IconRenderMode = entries.firstOrNull { it.key == key } ?: SYSTEM

        /** The modes the Theme > Icons chip row offers — ICON_FORGE only while the kill-switch is on. */
        fun selectable(forgeEnabled: Boolean = IconForgeAvailability.FORGE_ENABLED): List<IconRenderMode> =
            entries.filter { it != ICON_FORGE || forgeEnabled }
    }
}

/** Icon Forge's three rendering treatments (plan §4.1). Only meaningful when [IconRenderMode.ICON_FORGE] is active. */
enum class IconForgeStyle(val key: String, val label: String) {
    FAITHFUL("faithful", "Faithful"),
    BALANCED("balanced", "Balanced"),
    REIMAGINED("reimagined", "Reimagined");

    companion object {
        fun fromKey(key: String?): IconForgeStyle = entries.firstOrNull { it.key == key } ?: BALANCED
    }
}

/**
 * Per-app icon override state, keyed by [MainActivity.AppEntry.component]'s flattened string
 * ([android.content.ComponentName.flattenToString]). [locked] freezes the app's current resolved
 * icon against future global mode/pack/theme changes; [hasCustomImage] mirrors the existing custom
 * folder icon convention ([MainActivity.folderIconFile]) — a user-picked image stored app-private,
 * never referenced by path here since the file's existence on disk is the source of truth.
 */
data class AppIconOverride(
    val componentKey: String,
    val locked: Boolean = false,
    val hasCustomImage: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("componentKey", componentKey)
        put("locked", locked)
        put("hasCustomImage", hasCustomImage)
    }

    companion object {
        fun fromJson(json: JSONObject): AppIconOverride = AppIconOverride(
            componentKey = json.getString("componentKey"),
            locked = json.optBoolean("locked", false),
            hasCustomImage = json.optBoolean("hasCustomImage", false)
        )
    }
}

/** Icon Forge's global settings (plan §4). [overrides] is keyed by [AppIconOverride.componentKey]. */
data class IconForgeSettings(
    val renderMode: IconRenderMode = IconRenderMode.SYSTEM,
    val forgeStyle: IconForgeStyle = IconForgeStyle.BALANCED,
    val selectedIconPackPackage: String? = null,
    val overrides: Map<String, AppIconOverride> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("renderMode", renderMode.key)
        put("forgeStyle", forgeStyle.key)
        put("selectedIconPackPackage", selectedIconPackPackage ?: JSONObject.NULL)
        put("overrides", JSONObject().apply {
            overrides.forEach { (key, override) -> put(key, override.toJson()) }
        })
    }

    /**
     * The settings the launcher actually acts on: with [IconForgeAvailability.FORGE_ENABLED] off, a
     * persisted ICON_FORGE selection degrades to SYSTEM at read time. A pure view over the stored
     * value — [renderMode] is the only field ever coerced, and no save path writes a coerced
     * renderMode back (mode saves always set it explicitly), so the stored selection survives for
     * when the switch flips back on.
     */
    fun effective(forgeEnabled: Boolean = IconForgeAvailability.FORGE_ENABLED): IconForgeSettings =
        if (!forgeEnabled && renderMode == IconRenderMode.ICON_FORGE) {
            copy(renderMode = IconRenderMode.SYSTEM)
        } else {
            this
        }

    companion object {
        val DEFAULT = IconForgeSettings()

        fun fromJson(json: JSONObject?): IconForgeSettings {
            if (json == null) return DEFAULT
            val overridesJson = json.optJSONObject("overrides")
            val overrides = overridesJson?.keys()?.asSequence()
                ?.mapNotNull { key ->
                    val obj = overridesJson.optJSONObject(key) ?: return@mapNotNull null
                    runCatching { key to AppIconOverride.fromJson(obj) }.getOrNull()
                }
                ?.toMap()
                ?: emptyMap()
            return IconForgeSettings(
                renderMode = IconRenderMode.fromKey(json.optString("renderMode", IconRenderMode.SYSTEM.key)),
                forgeStyle = IconForgeStyle.fromKey(json.optString("forgeStyle", IconForgeStyle.BALANCED.key)),
                selectedIconPackPackage = if (json.isNull("selectedIconPackPackage")) null else {
                    json.optString("selectedIconPackPackage").ifBlank { null }
                },
                overrides = overrides
            )
        }
    }
}

/**
 * What one app actually renders as — the outcome of [IconResolution.decide]. Deliberately separate
 * from [IconRenderMode]: that enum is the persisted, user-selectable setting (and drives the Theme >
 * Icons chip row), while [ELYSIUM_FALLBACK] is a resolution outcome nobody can select — it is what
 * the built-in Elysium pack does for an app it ships no icon for.
 */
enum class IconResolutionDecision {
    /** The app's stock icon, untouched. */
    SYSTEM,

    /** A drawable supplied by the selected icon pack — including a genuine bundled Elysium asset. */
    ICON_PACK,

    /** Icon Forge's deterministic re-render of the stock artwork ([IconForgeRenderer]). */
    ICON_FORGE,

    /**
     * The dynamic Elysium composition ([ElysiumFallbackIconRenderer]): matte tile → accent-tinted
     * paint → one white letter, composed at runtime for any app the built-in pack has no supplied
     * icon for.
     */
    ELYSIUM_FALLBACK
}

/**
 * The resolution order from docs/ICON_FORGE_MASTER_PLAN.md §4.2 as a pure, table-testable
 * decision: which source wins for one app, given the global settings and whether the selected
 * icon pack has an appfilter entry for it. Kept free of Android types so JVM tests can drive
 * every precedence combination. The sole caller is `MainActivity.resolveAppIcon` — used by both
 * `loadApps()` (all live surfaces) and the Theme > Icons preview — which turns the decision into
 * a Drawable.
 */
object IconResolution {
    /**
     * A locked app keeps its current resolved icon, which before Phase 4's lock/override UI is
     * always the stock one; ICON_FORGE decisions are rendered by the caller (`forgedAppIcon`),
     * which itself falls back to stock on any render failure — the caller, not this precedence
     * logic, owns that degradation.
     *
     * An [IconRenderMode.ICON_PACK] miss depends on which pack is selected. The built-in Elysium
     * pack ([packIsElysiumBundled]) covers its misses with the dynamic composition, so *every*
     * installed app gets an Elysium-styled icon with no per-app resource — supplied assets always
     * win first ([packHasEntry] is checked before the fallback). A third-party pack's misses still
     * fall through to SYSTEM: filling someone else's pack with Elysium tiles would be a visual
     * mismatch, not a courtesy.
     */
    fun decide(
        settings: IconForgeSettings,
        componentKey: String,
        packHasEntry: Boolean,
        packIsElysiumBundled: Boolean = false
    ): IconResolutionDecision {
        if (settings.overrides[componentKey]?.locked == true) return IconResolutionDecision.SYSTEM
        return when (settings.renderMode) {
            IconRenderMode.SYSTEM -> IconResolutionDecision.SYSTEM
            IconRenderMode.ICON_PACK -> when {
                packHasEntry -> IconResolutionDecision.ICON_PACK
                packIsElysiumBundled -> IconResolutionDecision.ELYSIUM_FALLBACK
                else -> IconResolutionDecision.SYSTEM
            }
            IconRenderMode.ICON_FORGE -> IconResolutionDecision.ICON_FORGE
        }
    }
}

/**
 * SharedPreferences-backed persistence for [IconForgeSettings], mirroring [FolderStudioStore]'s
 * convention. All public operations are synchronized on [lock] so concurrent [setOverride]/
 * [clearOverride] calls read-modify-write atomically instead of racing and dropping updates.
 */
class IconForgeSettingsStore(private val prefs: SharedPreferences) {
    private val lock = Any()

    fun load(): IconForgeSettings = synchronized(lock) {
        val raw = prefs.getString(KEY, null) ?: return@synchronized IconForgeSettings.DEFAULT
        val json = runCatching { JSONObject(raw) }.getOrNull()
        IconForgeSettings.fromJson(json)
    }

    fun save(settings: IconForgeSettings) = synchronized(lock) {
        prefs.edit().putString(KEY, settings.toJson().toString()).apply()
    }

    fun setOverride(override: AppIconOverride) = synchronized(lock) {
        val current = load()
        save(current.copy(overrides = current.overrides + (override.componentKey to override)))
    }

    fun clearOverride(componentKey: String) = synchronized(lock) {
        val current = load()
        if (!current.overrides.containsKey(componentKey)) return@synchronized
        save(current.copy(overrides = current.overrides - componentKey))
    }

    companion object {
        private const val KEY = "icon_forge_settings"
    }
}
