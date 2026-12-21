package com.tmwrath.elysiumhome

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Imported font library — Theme > Fonts.
 *
 * Users import TTF/OTF files, which are copied into app-private storage (`filesDir/fonts/`) and
 * addressed here by stable generated ids — never by source filename or document URI. This file
 * holds the Android-free model, naming, resolution, and persistence layers so JVM tests can drive
 * every precedence and fail-safe combination; the Android layer (MainActivity) only copies/validates
 * font binaries and turns [ResolvedFont] outcomes into cached Typefaces.
 *
 * Ownership: the library, the global selection, the "use system font" escape hatch, and per-app
 * assignments are app-wide (same precedent as `theme_accent`/`icon_forge_settings`) and live in the
 * single [FontLibraryStore.KEY] JSON blob — deliberately absent from `WorkspaceKeys.owns`. Per-folder
 * assignments live in [FolderStudioState.font] so they follow the folder's workspace scope, Folder
 * Studio drafts, and [FolderReset] cleanup like every other per-folder setting.
 */

/** What one scope (global / app / folder) is set to. INHERIT defers to the next level down. */
enum class FontSelectionKind(val key: String) {
    INHERIT("inherit"),
    SYSTEM("system"),
    IMPORTED("imported");

    companion object {
        fun fromKey(key: String?): FontSelectionKind = entries.firstOrNull { it.key == key } ?: INHERIT
    }
}

/** A persisted font choice. [fontId] is only meaningful for [FontSelectionKind.IMPORTED]. */
data class FontSelection(val kind: FontSelectionKind, val fontId: String? = null) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind.key)
        put("fontId", if (kind == FontSelectionKind.IMPORTED) fontId else JSONObject.NULL)
    }

    companion object {
        val INHERIT = FontSelection(FontSelectionKind.INHERIT)
        val SYSTEM = FontSelection(FontSelectionKind.SYSTEM)

        fun imported(fontId: String) = FontSelection(FontSelectionKind.IMPORTED, fontId)

        fun fromJson(json: JSONObject?): FontSelection {
            if (json == null) return INHERIT
            return when (FontSelectionKind.fromKey(json.optString("kind"))) {
                FontSelectionKind.INHERIT -> INHERIT
                FontSelectionKind.SYSTEM -> SYSTEM
                FontSelectionKind.IMPORTED -> {
                    val id = if (json.isNull("fontId")) null else json.optString("fontId").ifBlank { null }
                    if (id == null) INHERIT else imported(id)
                }
            }
        }
    }
}

/**
 * One imported font's durable metadata. [fileName] is derived from the generated [id]
 * (`"$id.$ext"`) so the source path/name can never inject path segments into storage; the binary
 * itself lives only under `filesDir/fonts/`, never in SharedPreferences.
 */
data class ImportedFont(val id: String, val name: String, val fileName: String) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("fileName", fileName)
    }

    companion object {
        fun fromJson(json: JSONObject): ImportedFont = ImportedFont(
            id = json.getString("id"),
            name = json.getString("name"),
            fileName = json.getString("fileName")
        )
    }
}

/**
 * The app-wide font library. [global] is the Theme > Fonts selection (INHERIT behaves as system
 * default). [forceSystemFont] is the Settings accessibility escape hatch: when on, every surface
 * resolves to the system font regardless of any assignment. [appFonts] is keyed by
 * [android.content.ComponentName.flattenToString], mirroring [IconForgeSettings.overrides].
 */
data class FontLibrary(
    val fonts: List<ImportedFont> = emptyList(),
    val global: FontSelection = FontSelection.INHERIT,
    val forceSystemFont: Boolean = false,
    val appFonts: Map<String, FontSelection> = emptyMap()
) {
    fun font(id: String): ImportedFont? = fonts.firstOrNull { it.id == id }

    fun toJson(): JSONObject = JSONObject().apply {
        put("fonts", JSONArray().apply { fonts.forEach { put(it.toJson()) } })
        put("global", global.toJson())
        put("forceSystemFont", forceSystemFont)
        put("appFonts", JSONObject().apply {
            appFonts.forEach { (key, selection) -> put(key, selection.toJson()) }
        })
    }

    companion object {
        val DEFAULT = FontLibrary()

        fun fromJson(json: JSONObject?): FontLibrary {
            if (json == null) return DEFAULT
            val fontsJson = json.optJSONArray("fonts") ?: JSONArray()
            val fonts = (0 until fontsJson.length()).mapNotNull { i ->
                val obj = fontsJson.optJSONObject(i) ?: return@mapNotNull null
                runCatching { ImportedFont.fromJson(obj) }.getOrNull()
            }
            val appFontsJson = json.optJSONObject("appFonts")
            val appFonts = appFontsJson?.keys()?.asSequence()
                ?.mapNotNull { key ->
                    val obj = appFontsJson.optJSONObject(key) ?: return@mapNotNull null
                    key to FontSelection.fromJson(obj)
                }
                ?.toMap()
                ?: emptyMap()
            return FontLibrary(
                fonts = fonts,
                global = FontSelection.fromJson(json.optJSONObject("global")),
                forceSystemFont = json.optBoolean("forceSystemFont", false),
                appFonts = appFonts
            )
        }
    }
}

/** Deterministic display-name and file-extension rules for imported fonts. */
object FontNaming {
    const val MAX_NAME_LENGTH = 40
    const val FALLBACK_NAME = "Imported Font"

    private val SUPPORTED_EXTENSIONS = setOf("ttf", "otf")
    private val CONTROL_CHARS_EXCEPT_WHITESPACE = Regex("""[\p{Cntrl}&&[^\t\n\r]]""")
    private val WHITESPACE_RUN = Regex("""\s+""")

    /** Trims, strips control characters, collapses whitespace runs, and caps length. */
    fun sanitizeDisplayName(raw: String?): String {
        val cleaned = WHITESPACE_RUN.replace(CONTROL_CHARS_EXCEPT_WHITESPACE.replace(raw.orEmpty(), ""), " ").trim()
        if (cleaned.isEmpty()) return FALLBACK_NAME
        return if (cleaned.length > MAX_NAME_LENGTH) cleaned.substring(0, MAX_NAME_LENGTH).trimEnd() else cleaned
    }

    /**
     * Case-insensitively dedupes against [existing] by appending " (2)", " (3)", … so importing or
     * renaming to a taken name always yields the same deterministic result.
     */
    fun uniqueDisplayName(existing: Collection<String>, desired: String): String {
        val taken = existing.map { it.lowercase() }.toSet()
        if (desired.lowercase() !in taken) return desired
        val existingBase = existing.firstOrNull { it.equals(desired, ignoreCase = true) }
        val canonical = if (desired == desired.lowercase() && existingBase != null) existingBase else desired
        var n = 2
        while ("$canonical ($n)".lowercase() in taken) n++
        return "$canonical ($n)"
    }

    /** Lowercased "ttf"/"otf" for a supported source file name, else null. */
    fun supportedExtension(fileName: String?): String? {
        val name = fileName?.substringAfterLast('/')?.substringAfterLast('\\') ?: return null
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        return name.substring(dot + 1).lowercase().takeIf { it in SUPPORTED_EXTENSIONS }
    }
}

/** The outcome of [FontResolution.resolve] — what one label actually renders with. */
enum class ResolvedFontKind { SYSTEM, IMPORTED }

data class ResolvedFont(val kind: ResolvedFontKind, val fontId: String? = null) {
    companion object {
        val SYSTEM = ResolvedFont(ResolvedFontKind.SYSTEM)
        fun imported(fontId: String) = ResolvedFont(ResolvedFontKind.IMPORTED, fontId)
    }
}

/**
 * Resolution precedence as a pure, table-testable decision: app override > containing folder
 * override > global > system default. Fail-safe by construction: an IMPORTED selection whose font
 * was removed, is missing from the library, or fails [isUsable] (deleted/corrupt on disk) degrades
 * to INHERIT and falls through instead of crashing. [FontLibrary.forceSystemFont] is the Settings
 * "Use system font" escape hatch and wins over everything.
 *
 * Kept free of Android types; the sole Android caller (MainActivity's label typeface hook) supplies
 * [isUsable] from its Typeface cache so corrupt binaries degrade the same way removed fonts do.
 */
object FontResolution {
    fun resolve(
        app: FontSelection?,
        folder: FontSelection?,
        library: FontLibrary,
        isUsable: (String) -> Boolean = { id -> library.font(id) != null }
    ): ResolvedFont {
        if (library.forceSystemFont) return ResolvedFont.SYSTEM

        fun FontSelection?.step(fallback: () -> ResolvedFont): ResolvedFont = when {
            this == null || kind == FontSelectionKind.INHERIT -> fallback()
            kind == FontSelectionKind.SYSTEM -> ResolvedFont.SYSTEM
            fontId != null && isUsable(fontId) -> ResolvedFont.imported(fontId)
            else -> fallback() // removed/missing/corrupt import — degrade, never crash
        }

        return app.step {
            folder.step {
                when {
                    library.global.kind == FontSelectionKind.IMPORTED -> library.global.step { ResolvedFont.SYSTEM }
                    else -> ResolvedFont.SYSTEM
                }
            }
        }
    }
}

/**
 * SharedPreferences-backed persistence for [FontLibrary], mirroring [IconForgeSettingsStore]'s
 * convention: one JSON blob, synchronized read-modify-write, defensive parsing. Stores metadata
 * only — font binaries live in app-private files managed by the caller. [removeFont] deliberately
 * leaves dangling global/app assignments in place; [FontResolution] degrades them to
 * inheritance/system, which is the product's fail-safe removal contract.
 */
class FontLibraryStore(
    private val prefs: SharedPreferences,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    private val lock = Any()

    fun load(): FontLibrary = synchronized(lock) {
        val raw = prefs.getString(KEY, null) ?: return@synchronized FontLibrary.DEFAULT
        FontLibrary.fromJson(runCatching { JSONObject(raw) }.getOrNull())
    }

    fun save(library: FontLibrary) = synchronized(lock) {
        prefs.edit().putString(KEY, library.toJson().toString()).apply()
    }

    /**
     * Registers one imported font's metadata after the caller has copied its binary into
     * app-private storage under the returned [ImportedFont.fileName]. Returns null for unsupported
     * extensions (nothing is stored). Display names are sanitized and deduped deterministically;
     * generated ids are collision-proofed with "-2"/"-3" suffixes.
     */
    fun registerFont(rawName: String?, sourceFileName: String?): ImportedFont? = synchronized(lock) {
        val ext = FontNaming.supportedExtension(sourceFileName) ?: return@synchronized null
        val current = load()
        val desired = if (rawName == null) {
            sourceFileName!!.substringAfterLast('/').substringBeforeLast('.')
        } else rawName
        val name = FontNaming.uniqueDisplayName(
            current.fonts.map { it.name },
            FontNaming.sanitizeDisplayName(desired)
        )
        val baseId = idFactory()
        var id = baseId
        var n = 2
        while (current.font(id) != null) {
            id = "$baseId-$n"
            n++
        }
        val font = ImportedFont(id = id, name = name, fileName = "$id.$ext")
        save(current.copy(fonts = current.fonts + font))
        font
    }

    /** Renames an existing font (sanitized + deduped); returns the updated entry, or null if unknown. */
    fun renameFont(id: String, rawNewName: String?): ImportedFont? = synchronized(lock) {
        val current = load()
        val existing = current.font(id) ?: return@synchronized null
        val name = FontNaming.uniqueDisplayName(
            current.fonts.filter { it.id != id }.map { it.name },
            FontNaming.sanitizeDisplayName(rawNewName)
        )
        val updated = existing.copy(name = name)
        save(current.copy(fonts = current.fonts.map { if (it.id == id) updated else it }))
        updated
    }

    /** Drops the entry; the caller deletes the binary and invalidates any Typeface cache. */
    fun removeFont(id: String): Boolean = synchronized(lock) {
        val current = load()
        if (current.font(id) == null) return@synchronized false
        save(current.copy(fonts = current.fonts.filterNot { it.id == id }))
        true
    }

    fun setGlobal(selection: FontSelection) = synchronized(lock) { save(load().copy(global = selection)) }

    fun setForceSystemFont(force: Boolean) = synchronized(lock) { save(load().copy(forceSystemFont = force)) }

    fun setAppFont(componentKey: String, selection: FontSelection) = synchronized(lock) {
        val current = load()
        save(current.copy(appFonts = current.appFonts + (componentKey to selection)))
    }

    fun clearAppFont(componentKey: String) = synchronized(lock) {
        val current = load()
        if (!current.appFonts.containsKey(componentKey)) return@synchronized
        save(current.copy(appFonts = current.appFonts - componentKey))
    }

    companion object {
        const val KEY = "font_library"
    }
}
