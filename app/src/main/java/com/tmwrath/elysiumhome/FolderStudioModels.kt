package com.tmwrath.elysiumhome

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import org.json.JSONArray
import org.json.JSONObject

// Not a valid folder UUID, so it can safely reuse the same custom-icon file/picker plumbing
// (folderIconFile/hasCustomFolderIcon/openFolderIconPicker) as the Theme screen's global
// default-folder-style editor's own custom icon slot. Shared by MainActivity and SidebladeService.
const val DEFAULT_FOLDER_STYLE_ID = "__default_folder_style__"

/**
 * Folder Studio data model — see docs/ELYSIUM_FOLDER_STUDIO_SPEC.md.
 *
 * This is deliberately independent of [MainActivity]: it only deals in primitives (package name,
 * label, Android category int, JSON) so it can be unit-reasoned about without an Activity. The
 * legacy [MainActivity.FolderEntry] (id/name/childKeys) keeps being the source of truth for what
 * the launcher actually renders; [FolderStudioStore] holds the *additional* Folder Studio state
 * (style, rule, pinned/smart/excluded membership) keyed by the same folder id, so folders created
 * before Folder Studio existed keep working and simply default to Follow Default Style / no rule.
 */

/**
 * The outer folder silhouette. There is no longer a separate user-facing "Folder Shape" control:
 * the silhouette is derived entirely from the chosen Folder Icon (see [FolderStyleConfig.silhouetteForIconKey])
 * so the two can never disagree. This enum is the rendering decision only — it carries no persisted state.
 */
enum class FolderSilhouette {
    /** Full oval — the "Circle" folder icon. */
    CIRCLE,
    /** Gently rounded square (small corner radius) — the "Square" folder icon. */
    SOFT_SQUARE,
    /** Strongly rounded square — the "Rounded" and "Folder" folder icons. */
    ROUNDED
}

/**
 * Which folder-icon glyph is used when the app-preview grid isn't shown (empty folder, or grid
 * off). [label] is deliberately short — it is rendered directly as chip text in Folder Studio's
 * icon-source selector, so a verbose sentence-length label is what caused it to overflow/clip
 * narrow screens (spec Issue 6).
 */
enum class FolderIconSource(val key: String, val label: String) {
    DEFAULT("default", "Default"),
    BUILT_IN("built_in", "Built-in"),
    CUSTOM("custom", "Custom");

    companion object {
        fun fromKey(key: String?): FolderIconSource = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * Per-folder visual override set. Saved independently of the folder's Follow-Default-Style switch
 * so turning inheritance on and back off restores the last custom design (per spec).
 */
data class FolderStyleConfig(
    val surfaceColor: Int = DEFAULT_SURFACE,
    val accentColor: Int? = null, // null = follow the launcher's current accent
    val textColor: Int = DEFAULT_TEXT,
    /** On: render up to four contained-app icons in a grid inside the folder. Off: render the chosen icon/image instead. */
    val showAppPreviewGrid: Boolean = false,
    val iconSource: FolderIconSource = FolderIconSource.DEFAULT,
    /** One of the built-in Theme folder-icon glyph keys (square/rounded/circle/dots); used when [iconSource] is [FolderIconSource.BUILT_IN]. */
    val builtInIconKey: String = "square",
    /** Surface fill opacity; the only control for surface transparency. 0 is a genuine no-fill state. */
    val transparencyPercent: Int = 100,
    val borderEnabled: Boolean = false,
    val borderColor: Int = DEFAULT_BORDER,
    val borderWidthDp: Int = 1
) {
    fun toJson(): JSONObject = JSONObject().apply {
        // No "shape" key is written anymore: Folder Icon ([builtInIconKey]) is the sole silhouette
        // source. Legacy blobs that still carry "shape" are read once for backward compatibility in
        // [fromJson], but nothing new relies on it.
        put("surfaceColor", surfaceColor)
        put("accentColor", accentColor ?: JSONObject.NULL)
        put("textColor", textColor)
        put("showAppPreviewGrid", showAppPreviewGrid)
        put("iconSource", iconSource.key)
        put("builtInIconKey", builtInIconKey)
        put("transparencyPercent", transparencyPercent)
        put("borderEnabled", borderEnabled)
        put("borderColor", borderColor)
        put("borderWidthDp", borderWidthDp)
    }

    companion object {
        const val DEFAULT_SURFACE = 0xFF1E1E1E.toInt()
        const val DEFAULT_TEXT = 0xFFF8F8F8.toInt()
        const val DEFAULT_BORDER = 0xFFFFFFFF.toInt()
        val DEFAULT = FolderStyleConfig()

        /** The four built-in folder-icon glyph keys. "dots" renders as the "Folder" icon (key kept for persistence). */
        val ICON_KEYS = listOf("square", "rounded", "circle", "dots")

        /** Coerces any stored/legacy key to a known folder-icon key, defaulting to "square". */
        fun coerceIconKey(key: String?): String = if (key in ICON_KEYS) key!! else "square"

        /**
         * The one and only silhouette decision: outer folder shape is a pure function of the chosen
         * folder icon. Extracted here (away from the Android renderer) so it is unit-testable and so
         * the home grid, dock, drawer, and large previews cannot diverge.
         */
        fun silhouetteForIconKey(key: String?): FolderSilhouette = when (coerceIconKey(key)) {
            "circle" -> FolderSilhouette.CIRCLE
            "square" -> FolderSilhouette.SOFT_SQUARE
            else -> FolderSilhouette.ROUNDED // "rounded" and "dots"/Folder share the strong-rounded silhouette
        }

        /**
         * [legacyHasCustomIcon] carries whether this folder already has a custom-image file on disk from
         * before [FolderIconSource] existed. Blobs saved before that field existed have no "iconSource"
         * key at all; for those (and only those) a pre-existing custom icon must still win so upgrading
         * doesn't silently drop a folder's picture. Any blob that already has "iconSource" was saved by
         * this code and is trusted as-is.
         */
        fun fromJson(json: JSONObject?, legacyHasCustomIcon: Boolean = false): FolderStyleConfig {
            if (json == null) return if (legacyHasCustomIcon) DEFAULT.copy(iconSource = FolderIconSource.CUSTOM) else DEFAULT
            val iconSource = if (json.has("iconSource")) {
                FolderIconSource.fromKey(json.optString("iconSource"))
            } else if (legacyHasCustomIcon) {
                FolderIconSource.CUSTOM
            } else {
                FolderIconSource.DEFAULT
            }
            // Folders saved by an earlier build that offered an explicit "Transparent" surface swatch
            // persisted that as this separate flag; fold it into transparencyPercent=0 so those folders
            // keep rendering with no surface fill now that opacity is the only transparency control.
            val legacySurfaceTransparent = json.optBoolean("surfaceTransparent", false)
            // Folder-icon style is now the sole silhouette source. Prefer an explicit "builtInIconKey";
            // otherwise fall back once to a legacy "shape" (its keys are identical to the icon keys),
            // so folders saved before the two controls were merged keep their look instead of resetting.
            val builtInIconKey = coerceIconKey(
                when {
                    json.has("builtInIconKey") -> json.optString("builtInIconKey")
                    json.has("shape") -> json.optString("shape")
                    else -> "square"
                }
            )
            return FolderStyleConfig(
                surfaceColor = json.optInt("surfaceColor", DEFAULT_SURFACE),
                accentColor = if (json.isNull("accentColor")) null else json.optInt("accentColor"),
                textColor = json.optInt("textColor", DEFAULT_TEXT),
                showAppPreviewGrid = json.optBoolean("showAppPreviewGrid", false),
                iconSource = iconSource,
                builtInIconKey = builtInIconKey,
                transparencyPercent = if (legacySurfaceTransparent) 0 else json.optInt("transparencyPercent", 100).coerceIn(0, 100),
                borderEnabled = json.optBoolean("borderEnabled", false),
                borderColor = json.optInt("borderColor", DEFAULT_BORDER),
                borderWidthDp = json.optInt("borderWidthDp", 1).coerceIn(1, 8)
            )
        }
    }
}

enum class FolderRuleSource(val key: String, val label: String) {
    NONE("none", "Manual only"),
    DEVELOPER("developer", "Developer"),
    CATEGORY("category", "Play Store category"),
    SMART_TAG("smart_tag", "Smart tag");

    companion object {
        fun fromKey(key: String?): FolderRuleSource = entries.firstOrNull { it.key == key } ?: NONE
    }
}

enum class FolderUpdateMode(val key: String, val label: String) {
    LIVE("live", "Live Smart Folder"),
    POPULATE_ONCE("populate_once", "Populate Once");

    companion object {
        fun fromKey(key: String?): FolderUpdateMode = entries.firstOrNull { it.key == key } ?: LIVE
    }
}

/**
 * A folder's automatic-organization rule. [matchValue] holds the developer key, category key, or
 * smart-tag path (e.g. "Entertainment > Audio") depending on [source]. [updateMode] only matters
 * while the rule is being edited/populated — once a Populate Once review is confirmed the matches
 * are folded into plain pinned members and the rule reverts to [FolderRuleSource.NONE].
 */
data class FolderRule(
    val source: FolderRuleSource = FolderRuleSource.NONE,
    val matchValue: String = "",
    val updateMode: FolderUpdateMode = FolderUpdateMode.LIVE
) {
    val isActive: Boolean get() = source != FolderRuleSource.NONE && matchValue.isNotBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("source", source.key)
        put("matchValue", matchValue)
        put("updateMode", updateMode.key)
    }

    companion object {
        val NONE = FolderRule()

        fun fromJson(json: JSONObject?): FolderRule {
            if (json == null) return NONE
            return FolderRule(
                source = FolderRuleSource.fromKey(json.optString("source", FolderRuleSource.NONE.key)),
                matchValue = json.optString("matchValue", ""),
                updateMode = FolderUpdateMode.fromKey(json.optString("updateMode", FolderUpdateMode.LIVE.key))
            )
        }
    }
}

data class FolderStylePreset(
    val id: String,
    val name: String,
    val style: FolderStyleConfig,
    val isBuiltIn: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("style", style.toJson())
        put("isBuiltIn", isBuiltIn)
    }

    companion object {
        fun fromJson(json: JSONObject): FolderStylePreset = FolderStylePreset(
            id = json.getString("id"),
            name = json.getString("name"),
            style = FolderStyleConfig.fromJson(json.optJSONObject("style")),
            isBuiltIn = json.optBoolean("isBuiltIn", false)
        )
    }
}

/**
 * A reusable organizational recipe (spec: "Save Folder Template"). Deliberately does not carry
 * actual app membership, exclusions, or the folder's persisted name — applying a template always
 * re-runs the population review rather than silently importing whatever matched when it was saved.
 */
data class FolderTemplate(
    val id: String,
    val name: String,
    val suggestedName: String,
    val style: FolderStyleConfig?,
    val rule: FolderRule
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("suggestedName", suggestedName)
        put("style", style?.toJson() ?: JSONObject.NULL)
        put("rule", rule.toJson())
    }

    companion object {
        fun fromJson(json: JSONObject): FolderTemplate = FolderTemplate(
            id = json.getString("id"),
            name = json.getString("name"),
            suggestedName = json.optString("suggestedName", json.getString("name")),
            style = json.optJSONObject("style")?.let { FolderStyleConfig.fromJson(it) },
            rule = FolderRule.fromJson(json.optJSONObject("rule"))
        )
    }
}

/**
 * Full Folder-Studio-managed state for one folder. Persisted separately from the legacy
 * [MainActivity.FolderEntry] so pre-existing folders are untouched until first opened in the
 * studio. [pinnedKeys] are manual inclusions (survive rule changes); [excludedKeys] are
 * folder-specific smart-match exclusions that survive rule re-evaluation until explicitly restored.
 */
data class FolderStudioState(
    val folderId: String,
    val followDefaultStyle: Boolean = true,
    val style: FolderStyleConfig = FolderStyleConfig.DEFAULT,
    val font: FontSelection = FontSelection.INHERIT,
    val rule: FolderRule = FolderRule.NONE,
    val pinnedKeys: List<String> = emptyList(),
    val excludedKeys: Set<String> = emptySet()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("followDefaultStyle", followDefaultStyle)
        put("style", style.toJson())
        put("font", font.toJson())
        put("rule", rule.toJson())
        put("pinnedKeys", JSONArray(pinnedKeys))
        put("excludedKeys", JSONArray(excludedKeys.toList()))
    }

    companion object {
        fun fromJson(
            folderId: String,
            json: JSONObject?,
            legacyChildKeys: List<String> = emptyList(),
            legacyHasCustomIcon: Boolean = false
        ): FolderStudioState {
            if (json == null) {
                val style = if (legacyHasCustomIcon) FolderStyleConfig.DEFAULT.copy(iconSource = FolderIconSource.CUSTOM) else FolderStyleConfig.DEFAULT
                return FolderStudioState(folderId = folderId, style = style, pinnedKeys = legacyChildKeys)
            }
            fun JSONArray?.strings(): List<String> = (0 until (this?.length() ?: 0)).map { this!!.getString(it) }
            return FolderStudioState(
                folderId = folderId,
                followDefaultStyle = json.optBoolean("followDefaultStyle", true),
                style = FolderStyleConfig.fromJson(json.optJSONObject("style"), legacyHasCustomIcon),
                font = FontSelection.fromJson(json.optJSONObject("font")),
                rule = FolderRule.fromJson(json.optJSONObject("rule")),
                pinnedKeys = json.optJSONArray("pinnedKeys").strings(),
                excludedKeys = json.optJSONArray("excludedKeys").strings().toSet()
            )
        }
    }
}

/**
 * Local, offline classification. Elysium Home has no Play Store scraping/network integration, so
 * "Play Store category" here is Android's local [ApplicationInfo.category] (API 26+, else
 * undefined) and "developer" is approximated from the package name's reverse-domain prefix —
 * both graceful local stand-ins for the metadata the spec describes, per its own allowance for
 * "sideloaded, removed, region-restricted, or unavailable apps" needing local classification.
 */
object FolderClassifier {
    private val CATEGORY_LABELS = mapOf(
        ApplicationInfo.CATEGORY_GAME to "Games",
        ApplicationInfo.CATEGORY_AUDIO to "Audio",
        ApplicationInfo.CATEGORY_VIDEO to "Video",
        ApplicationInfo.CATEGORY_IMAGE to "Image",
        ApplicationInfo.CATEGORY_SOCIAL to "Social",
        ApplicationInfo.CATEGORY_NEWS to "News",
        ApplicationInfo.CATEGORY_MAPS to "Maps & Navigation",
        ApplicationInfo.CATEGORY_PRODUCTIVITY to "Productivity",
        ApplicationInfo.CATEGORY_UNDEFINED to "Other"
    )

    /** Top-level smart-tag grouping per local category, mirroring the spec's Entertainment>Audio example. */
    private val CATEGORY_SMART_PATH = mapOf(
        ApplicationInfo.CATEGORY_GAME to "Entertainment > Games",
        ApplicationInfo.CATEGORY_AUDIO to "Entertainment > Audio",
        ApplicationInfo.CATEGORY_VIDEO to "Entertainment > Video",
        ApplicationInfo.CATEGORY_IMAGE to "Media > Photo & Image",
        ApplicationInfo.CATEGORY_SOCIAL to "Social",
        ApplicationInfo.CATEGORY_NEWS to "News & Reading",
        ApplicationInfo.CATEGORY_MAPS to "Travel > Navigation",
        ApplicationInfo.CATEGORY_PRODUCTIVITY to "Productivity"
    )

    /** Package/name keyword hints used when the local category is undefined or too broad. */
    private val KEYWORD_SMART_PATHS = listOf(
        listOf("spotify", "music", "audio", "podcast", "radio") to "Entertainment > Audio",
        listOf("video", "netflix", "youtube", "stream", "tv") to "Entertainment > Video",
        listOf("game", "games") to "Entertainment > Games",
        listOf("photo", "camera", "gallery", "image") to "Media > Photo & Image",
        listOf("chat", "messenger", "social") to "Social",
        listOf("news", "reader", "rss") to "News & Reading",
        listOf("map", "navigat", "transit") to "Travel > Navigation",
        listOf("bank", "wallet", "pay", "finance") to "Finance"
    )

    fun categoryKey(category: Int): String = category.toString()

    fun categoryLabel(category: Int): String = CATEGORY_LABELS[category] ?: "Other"

    fun knownCategories(): List<Pair<Int, String>> = CATEGORY_LABELS.entries
        .filter { it.key != ApplicationInfo.CATEGORY_UNDEFINED }
        .map { it.key to it.value }

    fun developerKey(packageName: String): String {
        val parts = packageName.split(".")
        return if (parts.size >= 2) "${parts[0]}.${parts[1]}" else packageName
    }

    fun developerLabel(packageName: String): String =
        developerKey(packageName).substringAfterLast(".").replaceFirstChar { it.uppercase() }

    /** Best-effort hierarchical smart tag such as "Entertainment > Audio" for one app. */
    fun smartTagPath(packageName: String, label: String, category: Int): String {
        val haystack = "$packageName $label".lowercase()
        KEYWORD_SMART_PATHS.forEach { (keywords, path) ->
            if (keywords.any { haystack.contains(it) }) return path
        }
        return CATEGORY_SMART_PATH[category] ?: "Other"
    }

    fun matches(rule: FolderRule, packageName: String, label: String, category: Int): Boolean {
        if (!rule.isActive) return false
        return when (rule.source) {
            FolderRuleSource.DEVELOPER -> developerKey(packageName) == rule.matchValue
            FolderRuleSource.CATEGORY -> categoryKey(category) == rule.matchValue
            FolderRuleSource.SMART_TAG -> {
                val path = smartTagPath(packageName, label, category)
                path == rule.matchValue || path.startsWith("${rule.matchValue} >") || rule.matchValue.startsWith("$path >")
            }
            FolderRuleSource.NONE -> false
        }
    }
}

/** One installed launchable app, reduced to the primitives preset resolution needs. [componentKey] is the flattened "pkg/class" form used in folder member keys. */
data class InstalledAppRef(
    val label: String,
    val packageName: String,
    val componentKey: String
)

/**
 * A single folder preset — a curated list of apps resolved either by exact component names or by
 * alternative keywords matched against installed package names and labels. A preset only ever
 * yields apps that are actually installed on the device.
 */
data class FolderAppPreset(
    val id: String,
    val name: String,
    val blurb: String,
    val exactComponents: List<String> = emptyList(),
    /** Curated package-level examples learned from Tyler's corrected Wrath Picks layout. */
    val exactPackages: List<String> = emptyList(),
    val keywordSlots: List<List<String>> = emptyList(),
    /** When true, this preset is part of a bundle and shouldn't be shown individually */
    val isBundleMember: Boolean = false,
    /** Optional parent preset ID — when set, this folder will be created as a subfolder of the parent */
    val parentPresetId: String? = null
)

/**
 * A bundle preset — creates multiple folders at once from a list of member presets.
 * Each member becomes its own folder with its own resolved apps.
 */
data class FolderBundlePreset(
    val id: String,
    val name: String,
    val blurb: String,
    val memberPresetIds: List<String>,
    /** Optional scope rule to apply to all member folders */
    val scopeSource: FolderRuleSource = FolderRuleSource.NONE,
    val scopeMatchValue: String = ""
)

/** Built-in folder app presets plus the pure resolution logic that maps them onto installed apps. */
object FolderAppPresets {

    /** Individual presets */
    val ALL: List<FolderAppPreset> = listOf(
        FolderAppPreset(
            id = "tm_wrath",
            name = "T.M. Wrath",
            blurb = "EvoKB, Raven Writer, edenAudio, AudioStudio",
            isBundleMember = true,
            exactComponents = listOf(
                "com.tmwrath.evokb/com.tmwrath.evokb.MainActivity",
                "com.tmwrath.ravenwriter/com.tmwrath.ravenwriter.MainActivity",
                "com.tmwrath.edenaudio/app.edenaudio.MainActivity",
                "com.tmwrath.audiostudio/com.tmwrath.audiostudio.MainActivity"
            ),
            exactPackages = listOf("com.tmwrath.audiostudio", "com.tmwrath.edenaudio", "com.tmwrath.evokb", "com.tmwrath.ravenwriter")
        ),
        FolderAppPreset(
            id = "financial",
            name = "Financial",
            blurb = "Banking, finance, wallet apps",
            isBundleMember = true,
            exactPackages = listOf("com.affirm.central", "com.creditkarma.mobile", "com.google.android.apps.walletnfcrel", "com.myklarnamobile", "com.skylacu.skylacu", "com.squareup.cash", "org.ncsecu.mobile"),
            keywordSlots = listOf(
                listOf("bank", "banking"),
                listOf("finance", "financial"),
                listOf("wallet", "pay"),
                listOf("venmo", "cash app", "paypal", "zelle")
            )
        ),
        FolderAppPreset(
            id = "shopping",
            name = "Shopping",
            blurb = "Shopping, stores, marketplaces, delivery",
            isBundleMember = true,
            exactPackages = listOf("com.amazon.mShop.android.shopping", "com.chewy.android", "com.vistaauction.bidding"),
            keywordSlots = listOf(
                listOf("shopping", "shop"),
                listOf("store", "marketplace"),
                listOf("amazon shopping", "amazon"),
                listOf("walmart"),
                listOf("target"),
                listOf("ebay"),
                listOf("etsy"),
                listOf("best buy"),
                listOf("aliexpress", "temu", "shein"),
                listOf("instacart", "delivery")
            )
        ),
        FolderAppPreset(
            id = "ai",
            name = "AI",
            blurb = "AI assistants, chatbots, creative AI",
            isBundleMember = true,
            parentPresetId = "productivity",
            exactPackages = listOf("com.google.android.apps.bard", "com.openai.chatgpt", "com.suno.android"),
            keywordSlots = listOf(
                listOf("chatgpt", "openai"),
                listOf("gemini", "bard"),
                listOf("claude", "anthropic"),
                listOf("copilot"),
                listOf("perplexity"),
                listOf("midjourney"),
                listOf("stable diffusion")
            )
        ),
        FolderAppPreset(
            id = "photography",
            name = "Photography",
            blurb = "Camera, photo editing, gallery",
            isBundleMember = true,
            exactPackages = listOf("app.alextran.immich", "com.google.android.GoogleCamera", "com.google.android.apps.photos", "com.google.ar.lens", "com.handycloset.android.photolayers", "com.pcvirt.ImageEditor"),
            keywordSlots = listOf(
                listOf("camera"),
                listOf("gallery", "photos"),
                listOf("photo editor", "snapseed", "vsco", "lightroom"),
                listOf("instagram")
            )
        ),
        FolderAppPreset(
            id = "communication",
            name = "Communication",
            blurb = "Phone, messages, contacts, email",
            isBundleMember = true,
            exactPackages = listOf("com.google.android.apps.googlevoice", "com.google.android.apps.messaging", "com.google.android.apps.tachyon", "com.google.android.contacts", "com.google.android.dialer", "com.google.android.gm", "org.telegram.messenger.web"),
            keywordSlots = listOf(
                listOf("phone", "dialer"),
                listOf("messages", "messaging", "sms"),
                listOf("contacts", "people"),
                listOf("mail", "gmail", "outlook"),
                listOf("whatsapp", "telegram", "signal", "discord", "slack")
            )
        ),
        FolderAppPreset(
            id = "audio",
            name = "Audio",
            blurb = "Music, podcasts, audio apps",
            isBundleMember = true,
            parentPresetId = "entertainment",
            exactPackages = listOf("com.audible.application", "com.discogs.app", "com.enya.enyamusic.national", "com.google.android.accessibility.soundamplifier", "com.google.android.apps.recorder", "com.google.android.apps.youtube.music", "com.sonos.acr2", "com.sony.songpal.mdr", "com.tmwrath.soundboost"),
            keywordSlots = listOf(
                listOf("music", "spotify", "player", "tidal", "youtube music"),
                listOf("podcast", "podcasts"),
                listOf("audiobook", "audible"),
                listOf("recorder", "voice recorder")
            )
        ),
        FolderAppPreset(
            id = "games",
            name = "Gaming",
            blurb = "Games and gaming apps",
            isBundleMember = true,
            parentPresetId = "entertainment",
            exactPackages = listOf("com.activision.callofduty.shooter", "com.fun.lastwar.gp", "com.gamestar.perfectpiano", "com.valvesoftware.android.steam.community"),
            keywordSlots = listOf(
                listOf("game", "games"),
                listOf("playstation", "xbox", "nintendo"),
                listOf("steam"),
                listOf("epic games"),
                listOf("roblox", "minecraft", "fortnite")
            )
        ),
        FolderAppPreset(
            id = "home",
            name = "Home",
            blurb = "Smart home, automation, IoT",
            isBundleMember = true,
            exactPackages = listOf("com.google.android.apps.chromecast.app", "com.philips.lighting.hue2", "io.homeassistant.companion.android"),
            keywordSlots = listOf(
                listOf("home", "smart home"),
                listOf("hue", "philips"),
                listOf("nest", "google home"),
                listOf("alexa", "amazon"),
                listOf("homeassistant", "home assistant"),
                listOf("ifttt")
            )
        ),
        FolderAppPreset(
            id = "video",
            name = "Video",
            blurb = "Video players, streaming, editing",
            isBundleMember = true,
            parentPresetId = "entertainment",
            exactPackages = listOf("com.amazon.avod.thirdpartyclient", "com.cbs.app", "com.crunchyroll.crunchyroid", "com.deniscerri.ytdl", "com.google.android.videos", "com.google.android.youtube", "com.hidive.android", "com.hulu.plus", "com.netflix.mediaclient", "org.jellyfin.mobile", "org.videolan.vlc"),
            keywordSlots = listOf(
                listOf("youtube", "yt"),
                listOf("netflix"),
                listOf("hulu"),
                listOf("disney"),
                listOf("hbo", "max"),
                listOf("video player", "vlc", "mx player"),
                listOf("video editor", "capcut", "premiere")
            )
        ),
        FolderAppPreset(
            id = "productivity",
            name = "Productivity",
            blurb = "Productivity and work tools",
            isBundleMember = true,
            exactPackages = listOf("ch.protonmail.android", "com.collabora.libreoffice", "com.google.android.apps.docs", "com.google.android.apps.docs.editors.docs", "com.google.android.apps.labs.language.tailwind", "com.google.android.apps.magazines", "com.google.android.apps.pixel.aurelius", "com.microsoft.skydrive", "com.nextcloud.client", "com.pdfeditor.pdfeditorandriod", "it.niedermann.owncloud.notes", "md.obsidian", "org.ehub1100.eh.ui", "org.kde.kdeconnect_tp"),
            keywordSlots = listOf(
                listOf("docs", "google docs", "word"),
                listOf("sheets", "google sheets", "excel"),
                listOf("slides", "google slides", "powerpoint"),
                listOf("notion", "evernote", "onenote"),
                listOf("todo", "tasks", "reminder"),
                listOf("drive", "dropbox", "onedrive")
            )
        ),
        FolderAppPreset(
            id = "tools",
            name = "Tools",
            blurb = "Utilities, system tools",
            isBundleMember = true,
            parentPresetId = "productivity",
            exactPackages = listOf("bbl.intl.bambulab.com", "com.android.chrome", "com.android.settings", "com.android.vending", "com.barkinglabs.fi", "com.github.catfriend1.syncthingandroid", "com.google.android.apps.adm", "com.google.android.apps.credentialmanager", "com.google.android.apps.kids.familylink", "com.google.android.apps.maps", "com.google.android.apps.nbu.files", "com.google.android.apps.pixel.agent", "com.google.android.apps.pixel.creativeassistant", "com.google.android.apps.tips", "com.google.android.apps.translate", "com.google.android.apps.wear.companion", "com.google.android.apps.wearables.maestro.companion", "com.google.android.apps.weather", "com.google.android.calculator", "com.google.android.calendar", "com.google.android.deskclock", "com.google.android.googlequicksearchbox", "com.google.android.keep", "com.mixplorer.silver", "com.natewren.darkflightfree", "com.server.auditor.ssh.client", "com.tailscale.ipn", "com.termux", "com.teslacoilsw.launcher", "com.theappninjas.fakegpsjoystick", "com.tmwrath.elysiumhome", "com.ubnt.easyunifi", "com.vison.macrochip.hiturbo.fpv", "com.x8bit.bitwarden", "io.github.forkmaintainers.iceraven", "org.torproject.torbrowser"),
            keywordSlots = listOf(
                listOf("calculator", "calc"),
                listOf("calendar"),
                listOf("clock", "alarm"),
                listOf("notes", "notepad", "keep"),
                listOf("files", "file manager", "documents"),
                listOf("settings"),
                listOf("browser", "chrome", "firefox", "brave"),
                listOf("maps", "navigation", "waze")
            )
        ),
        FolderAppPreset(
            id = "bills",
            name = "Bills",
            blurb = "Bill pay, subscriptions, utilities",
            isBundleMember = true,
            parentPresetId = "financial",
            exactPackages = listOf("com.brighthouse.mybhn", "com.geico.mobile", "com.mobilgov.nc", "com.rutherford.smartapps", "com.tmobile.tuesdays", "com.tsfrm.tsfpaycanteen"),
            keywordSlots = listOf(
                listOf("bill", "bills"),
                listOf("payment", "pay"),
                listOf("subscription"),
                listOf("utility", "utilities"),
                listOf("electric", "gas", "water"),
                listOf("internet", "wifi"),
                listOf("insurance")
            )
        ),
        FolderAppPreset(
            id = "health",
            name = "Health",
            blurb = "Fitness, health, medical",
            isBundleMember = true,
            exactPackages = listOf("com.fitbit.FitbitMobile", "com.google.android.apps.safetyhub"),
            keywordSlots = listOf(
                listOf("health", "fitness"),
                listOf("workout", "exercise", "gym"),
                listOf("medical", "doctor", "hospital"),
                listOf("pharmacy", "cvs", "walgreens"),
                listOf("sleep", "meditation", "calm", "headspace"),
                listOf("nutrition", "food", "diet")
            )
        ),
        FolderAppPreset(
            id = "food",
            name = "Food",
            blurb = "Food, cooking, and delivery",
            isBundleMember = true,
            parentPresetId = "health",
            exactPackages = listOf("com.apptionlabs.meater_app", "com.dd.doordash"),
            keywordSlots = listOf(
                listOf("food", "recipe", "cooking"),
                listOf("doordash", "uber eats", "grubhub", "meater")
            )
        ),
        FolderAppPreset(
            id = "entertainment",
            name = "Entertainment",
            blurb = "Streaming, social, entertainment",
            isBundleMember = true,
            keywordSlots = listOf(
                listOf("tiktok", "tik tok"),
                listOf("reddit"),
                listOf("twitter", "x"),
                listOf("facebook", "meta"),
                listOf("snapchat"),
                listOf("twitch"),
                listOf("entertainment")
            )
        )
    )

    /** Bundle presets — creates multiple folders at once */
    val BUNDLES: List<FolderBundlePreset> = listOf(
        FolderBundlePreset(
            id = "wrath_picks",
            name = "Wrath Picks",
            blurb = "Creates all your standard folders, including Shopping · Bills inside Financial · Tools and AI inside Productivity · Food inside Health · Video/Audio/Gaming inside Entertainment",
            memberPresetIds = listOf(
                "tm_wrath", "financial", "shopping", "ai", "photography", "communication",
                "audio", "games", "home", "video", "productivity", "tools", "bills", "health", "food", "entertainment"
            )
        )
    )

    /** Get presets that should be shown individually (not bundle-only members) */
    val SHOWABLE: List<FolderAppPreset> = ALL.filter { !it.isBundleMember }

    /** Resolve a bundle to all its member presets */
    fun resolveBundle(bundle: FolderBundlePreset): List<FolderAppPreset> =
        bundle.memberPresetIds.mapNotNull { id -> ALL.firstOrNull { it.id == id } }

    /**
     * Resolves every folder in the bundle and fills each with its installed matches. Empty folders
     * remain structural members so Wrath Picks always creates its complete standard hierarchy.
     */
    fun resolveBundleWithKeys(
        bundle: FolderBundlePreset,
        installed: List<InstalledAppRef>
    ): List<Pair<FolderAppPreset, List<String>>> {
        val members = resolveBundle(bundle)
        val exactOwners = members.asSequence()
            .flatMap { preset -> preset.exactPackages.asSequence().map { it to preset.id } }
            .toMap()
        val keysById = members.associate { it.id to LinkedHashSet<String>() }
        installed.forEach { app ->
            val exactOwner = exactOwners[app.packageName]
                ?: members.firstOrNull { preset ->
                    preset.exactComponents.any { target ->
                        target == app.componentKey || target.substringBefore('/') == app.packageName
                    }
                }?.id
            val owner = exactOwner ?: members.asSequence()
                .map { preset -> preset to keywordConfidence(preset, app) }
                .filter { it.second > 0 }
                .maxWithOrNull(
                    compareBy<Pair<FolderAppPreset, Int>> { it.second }
                        .thenBy { if (it.first.parentPresetId != null) 1 else 0 }
                )
                ?.first?.id
            if (owner != null) keysById.getValue(owner).add("app:${app.componentKey}")
        }
        val resolvedById = keysById.mapValues { it.value.toList() }
        return members.map { preset -> preset to resolvedById.getValue(preset.id) }
    }

    private fun keywordConfidence(preset: FolderAppPreset, app: InstalledAppRef): Int {
        val label = app.label.lowercase()
        val pkg = app.packageName.lowercase()
        return preset.keywordSlots.asSequence().flatten()
            .map { it.lowercase().trim() }
            // Very short aliases (notably "x") are too ambiguous for automatic filing.
            .filter { it.length >= 3 }
            .mapNotNull { keyword ->
                when {
                    label == keyword -> 1000 + keyword.length
                    label.contains(keyword) -> 500 + keyword.length
                    pkg.contains(keyword) -> 100 + keyword.length
                    else -> null
                }
            }
            .maxOrNull() ?: 0
    }

    /**
     * Resolves [preset] to "app:pkg/class" member keys for the apps that are actually installed.
     * An exact component that isn't found falls back to any installed launchable from the same
     * package (class-name drift across versions must not silently drop the app); keyword slots
     * take the first installed match so each slot contributes at most one app, and no app is
     * ever added twice.
     */
    fun resolveKeys(preset: FolderAppPreset, installed: List<InstalledAppRef>): List<String> {
        val keys = LinkedHashSet<String>()
        val usedComponents = HashSet<String>()
        preset.exactComponents.forEach { target ->
            val pkg = target.substringBefore('/')
            val hit = installed.firstOrNull { it.componentKey == target }
                ?: installed.firstOrNull { it.packageName == pkg }
            if (hit != null && usedComponents.add(hit.componentKey)) keys.add("app:${hit.componentKey}")
        }
        preset.exactPackages.forEach { pkg ->
            val hit = installed.firstOrNull { it.packageName == pkg }
            if (hit != null && usedComponents.add(hit.componentKey)) keys.add("app:${hit.componentKey}")
        }
        val packagesCuratedElsewhere = ALL.asSequence()
            .filterNot { it.id == preset.id }
            .flatMap { it.exactPackages.asSequence() }
            .toHashSet()
        preset.keywordSlots.forEach { alternatives ->
            val hit = installed.firstOrNull { app ->
                app.componentKey !in usedComponents &&
                    app.packageName !in packagesCuratedElsewhere &&
                    alternatives.any { alt ->
                        app.packageName.contains(alt, ignoreCase = true) || app.label.contains(alt, ignoreCase = true)
                    }
            }
            if (hit != null && usedComponents.add(hit.componentKey)) keys.add("app:${hit.componentKey}")
        }
        return keys.toList()
    }
}

/** SharedPreferences-backed persistence for everything Folder Studio adds on top of [MainActivity.FolderEntry]. */
class FolderStudioStore(private val prefs: SharedPreferences) {

    fun loadState(folderId: String, legacyChildKeys: List<String> = emptyList(), legacyHasCustomIcon: Boolean = false): FolderStudioState {
        val raw = prefs.getString(stateKey(folderId), null)
            ?: return FolderStudioState.fromJson(folderId, null, legacyChildKeys, legacyHasCustomIcon)
        val json = runCatching { JSONObject(raw) }.getOrNull()
        val state = FolderStudioState.fromJson(folderId, json, legacyChildKeys, legacyHasCustomIcon)
        // Early bundle creation wrote populated legacy children followed by an empty Studio state.
        // Repair only inactive/manual folders here; merging a live smart folder's materialized
        // matches would incorrectly turn generated members into permanent pinned members.
        return if (!state.rule.isActive && state.pinnedKeys.isEmpty() && legacyChildKeys.isNotEmpty()) {
            state.copy(pinnedKeys = legacyChildKeys.distinct())
        } else state
    }

    fun saveState(state: FolderStudioState) {
        prefs.edit().putString(stateKey(state.folderId), state.toJson().toString()).apply()
    }

    /** Keeps additions made from launcher/Sideblade hold menus visible in Folder Studio Items. */
    fun addPinnedKey(folderId: String, key: String, legacyChildKeys: List<String> = emptyList()) {
        val state = loadState(folderId, legacyChildKeys)
        if (key !in state.pinnedKeys) saveState(state.copy(pinnedKeys = state.pinnedKeys + key))
    }

    /** Keeps removals made from launcher hold menus synchronized with Folder Studio Items. */
    fun removePinnedKey(folderId: String, key: String) {
        val state = loadState(folderId)
        val exclusions = if (state.rule.isActive) state.excludedKeys + key else state.excludedKeys
        if (key in state.pinnedKeys || exclusions != state.excludedKeys) {
            saveState(state.copy(pinnedKeys = state.pinnedKeys - key, excludedKeys = exclusions))
        }
    }

    fun deleteState(folderId: String) {
        prefs.edit().remove(stateKey(folderId)).apply()
    }

    fun loadPresets(): List<FolderStylePreset> {
        val user = loadJsonArray("folder_style_presets").map { FolderStylePreset.fromJson(it) }
        return BUILT_IN_PRESETS + user
    }

    /** Assigns a fresh id when [preset].id is blank; returns the persisted preset. */
    fun savePreset(preset: FolderStylePreset): FolderStylePreset {
        val toSave = if (preset.id.isBlank()) preset.copy(id = java.util.UUID.randomUUID().toString()) else preset
        val existing = loadJsonArray("folder_style_presets").map { FolderStylePreset.fromJson(it) }.filterNot { it.isBuiltIn }
        val updated = existing.filterNot { it.id == toSave.id } + toSave
        saveJsonArray("folder_style_presets", updated.map { it.toJson() })
        return toSave
    }

    fun deletePreset(id: String) {
        val existing = loadJsonArray("folder_style_presets").map { FolderStylePreset.fromJson(it) }.filterNot { it.isBuiltIn }
        saveJsonArray("folder_style_presets", existing.filterNot { it.id == id }.map { it.toJson() })
    }

    fun loadTemplates(): List<FolderTemplate> = loadJsonArray("folder_templates").map { FolderTemplate.fromJson(it) }

    fun saveTemplate(template: FolderTemplate): FolderTemplate {
        val toSave = if (template.id.isBlank()) template.copy(id = java.util.UUID.randomUUID().toString()) else template
        val existing = loadTemplates().filterNot { it.id == toSave.id }
        saveJsonArray("folder_templates", (existing + toSave).map { it.toJson() })
        return toSave
    }

    fun deleteTemplate(id: String) {
        saveJsonArray("folder_templates", loadTemplates().filterNot { it.id == id }.map { it.toJson() })
    }

    private fun loadJsonArray(key: String): List<JSONObject> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private fun saveJsonArray(key: String, items: List<JSONObject>) {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    private fun stateKey(folderId: String) = "folder_${folderId}_studio"

    companion object {
        val BUILT_IN_PRESETS: List<FolderStylePreset> = listOf(
            FolderStylePreset("builtin_default", "Default", FolderStyleConfig.DEFAULT, isBuiltIn = true),
            FolderStylePreset(
                "builtin_glass",
                "Glass",
                FolderStyleConfig(iconSource = FolderIconSource.BUILT_IN, builtInIconKey = "rounded", transparencyPercent = 55, borderEnabled = true, borderWidthDp = 1),
                isBuiltIn = true
            ),
            FolderStylePreset(
                "builtin_circle",
                "Circle",
                FolderStyleConfig(iconSource = FolderIconSource.BUILT_IN, builtInIconKey = "circle"),
                isBuiltIn = true
            )
        )
    }
}
