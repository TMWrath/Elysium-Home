package com.tmwrath.elysiumhome.workspaces

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

const val WORKSPACE_SCHEMA_VERSION_KEY = "workspace_schema_version"
const val ACTIVE_WORKSPACE_ID_KEY = "active_workspace_id"
const val EDITING_WORKSPACE_ID_KEY = "editing_workspace_id"
private const val WORKSPACE_INDEX_KEY = "workspace_index_json"
private const val WORKSPACE_STATE_PREFIX = "workspace_state_"
private const val CURRENT_SCHEMA_VERSION = 2
private const val MAX_WORKSPACES = 5
const val DEMO_WORKSPACE_ID = "__elysium_demo__"
const val DEFAULT_DOCK_ENABLED = false
private const val DEMO_WORKSPACE_NAME = "Demo Showcase"

data class WorkspaceSummary(val id: String, val name: String, val order: Int)
class WorkspaceLimitException : IllegalStateException("Elysium supports up to five workspaces")
class ProtectedWorkspaceException : IllegalStateException("The Demo Showcase is protected")

/** Single authority for deciding which existing launcher preferences belong to a workspace. */
object WorkspaceKeys {
    fun owns(key: String): Boolean = when {
        key == "home_items" -> true
        key == "dock_items_ordered" || key == "dock_enabled" || key == "dock_items_per_page" || key == "dock_page_count" -> true
        key == "widgets_placed" || key == "widgets_sidebar_placed" -> true
        key == "widget_sidebar_enabled" || key == "widget_sidebar_side" || key == "widget_sidebar_top_dp" -> true
        key == "folder_ids" -> true
        key.startsWith("smart_organizer_") -> true
        key.startsWith("folder_") && (key.endsWith("_name") || key.endsWith("_children") || key.endsWith("_studio")) -> true
        key == "wallpaper_uri" || key == "wallpaper_lock_uri" || key == "wallpaper_special_locked_uri" || key == "wallpaper_special_apply_pending" || key == "wallpaper_source_kind" || key == "wallpaper_zoom_percent" || key == "wallpaper_fill" || key == "wallpaper_horizontal_position" || key == "wallpaper_color_match" -> true
        key.startsWith("wallpaper_preview_") -> true
        key.startsWith("wallpaper_tile") -> true
        key.startsWith("gesture_home_") -> true
        key.startsWith("sideblade_") && key.endsWith("_action") -> true
        else -> false
    }
}

class SharedPreferencesWorkspaceRepository(
    private val raw: SharedPreferences,
    initialize: Boolean = true,
    private val idFactory: () -> String = { UUID.randomUUID().toString() }
) {
    /**
     * Parsed workspace documents, cached against their raw serialized form. Without this cache,
     * EVERY workspace-owned preference read (folder ids/names/children, dock slots, home items,
     * wallpaper framing, ...) re-parsed the entire — potentially hundreds-of-KB — workspace JSON
     * document on the calling thread. Launcher rebuild paths issue these reads in a storm:
     * rebuildFavorites -> loadDockItems -> loadFolders (1 + 2 per folder), then per dock folder
     * folderIconDrawable -> folderChildPreviewIcons -> resolveMemberIcon, which calls loadFolders()
     * again for every nested-folder child. Dozens of full-document parses plus O(apps) linear
     * scans with a flattenToString() allocation per comparison accumulated seconds of
     * main-thread work and ANR-ed on the window-focus event (2026-08-17 rango trace, pid 28899).
     *
     * Declared BEFORE the init block: init runs ensureMigrated(), which reads state, so a
     * later-positioned initializer would still be null during migration (property initializers
     * execute in declaration order).
     *
     * Correctness: SharedPreferences hands back the same in-memory String instance until any
     * write replaces it, and all in-process writers (MainActivity, SidebladeService, the
     * wallpaper engine) share the one raw SharedPreferences singleton, so a reference/content
     * comparison against the cached raw string observes every committed update. Writes made
     * through this repository refresh the cache in [commitState] with the exact persisted
     * string. A failed commit evicts the id so the next read re-parses from the raw store.
     */
    private val stateCache = ConcurrentHashMap<String, Pair<String, JSONObject>>()

    init { if (initialize) ensureMigrated() }

    fun list(): List<WorkspaceSummary> = readIndex().let { users ->
        users + WorkspaceSummary(DEMO_WORKSPACE_ID, DEMO_WORKSPACE_NAME, users.size)
    }
    fun active(): WorkspaceSummary = byId(raw.getString(ACTIVE_WORKSPACE_ID_KEY, null)) ?: list().first()
    fun editing(): WorkspaceSummary = byId(raw.getString(EDITING_WORKSPACE_ID_KEY, null)) ?: active()
    fun preferences(editing: Boolean = false): SharedPreferences = WorkspacePreferences(raw, this) {
        if (editing) this.editing().id else active().id
    }
    fun isDemoActive(): Boolean = active().id == DEMO_WORKSPACE_ID
    fun isDemo(id: String): Boolean = id == DEMO_WORKSPACE_ID

    /** Read selected string fields from an inactive workspace for lifecycle cleanup only. */
    fun workspaceStrings(id: String, vararg keys: String): List<String> {
        requireWorkspace(id)
        return keys.mapNotNull { readValue(id, it) as? String }
    }

    fun create(name: String): WorkspaceSummary {
        val current = readIndex()
        if (current.size >= MAX_WORKSPACES) throw WorkspaceLimitException()
        val workspace = WorkspaceSummary(idFactory(), name.trim().ifBlank { "Workspace ${current.size + 1}" }, current.size)
        writeIndex(current + workspace)
        writeState(workspace.id, JSONObject())
        return workspace
    }

    fun rename(id: String, name: String) {
        if (isDemo(id)) throw ProtectedWorkspaceException()
        requireWorkspace(id)
        writeIndex(readIndex().map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it })
    }

    fun setEditing(id: String) { requireWorkspace(id); raw.edit().putString(EDITING_WORKSPACE_ID_KEY, id).commit() }
    fun activate(id: String) { requireWorkspace(id); raw.edit().putString(ACTIVE_WORKSPACE_ID_KEY, id).commit() }

    /** Clear every launcher preference and immediately restore a real Main workspace. */
    fun factoryReset() {
        stateCache.clear()
        raw.edit().clear().commit()
        ensureMigrated()
    }

    fun delete(id: String) {
        if (isDemo(id)) throw ProtectedWorkspaceException()
        requireWorkspace(id)
        val remaining = readIndex().filterNot { it.id == id }.mapIndexed { index, item -> item.copy(order = index) }
        require(remaining.isNotEmpty()) { "The final workspace cannot be deleted" }
        val replacement = remaining.first().id
        val editor = raw.edit().remove(stateKey(id))
        if (active().id == id) editor.putString(ACTIVE_WORKSPACE_ID_KEY, replacement)
        if (editing().id == id) editor.putString(EDITING_WORKSPACE_ID_KEY, replacement)
        editor.putString(WORKSPACE_INDEX_KEY, encodeIndex(remaining)).commit()
        stateCache.remove(id)
    }

    internal fun readValue(workspaceId: String, key: String): Any? = decodeValue(readState(workspaceId).opt(key))
    internal fun contains(workspaceId: String, key: String): Boolean = readState(workspaceId).has(key)
    internal fun values(workspaceId: String): Map<String, Any?> {
        val state = readState(workspaceId)
        return state.keys().asSequence().associateWith { key -> decodeValue(state.opt(key)) }
    }
    /**
     * Demo never accepts launcher-layout mutations. Its Color Match switch is the one exception:
     * it is a safe, projection-only visual control and must survive the wallpaper preview engine
     * being recreated. No user workspace record is touched.
     */
    internal fun update(workspaceId: String, changes: Map<String, Any?>, removals: Set<String>, clear: Boolean): Boolean {
        requireWorkspace(workspaceId)
        if (isDemo(workspaceId)) {
            // Preview wraps the toggle and the matched palette before they reach this editor.
            // Keep the complete preview-only Color Match result together inside Demo state; applying
            // the system preview discards it instead of leaking these values into the user's theme.
            val allowedChanges = setOf(
                "wallpaper_color_match",
                "wallpaper_preview_value_wallpaper_color_match",
                "wallpaper_preview_value_theme_accent",
                "wallpaper_preview_value_theme_surface",
            )
            val allowedRemovals = setOf(
                "wallpaper_preview_removed_wallpaper_color_match",
                "wallpaper_preview_removed_theme_accent",
                "wallpaper_preview_removed_theme_surface",
            )
            if (clear || changes.keys.any { it !in allowedChanges } || removals.any { it !in allowedRemovals }) return true
            val state = readState(workspaceId)
            removals.forEach(state::remove)
            changes.forEach { (key, value) -> state.put(key, encodeValue(value)) }
            return commitState(workspaceId, state)
        }
        val state = if (clear) JSONObject() else readState(workspaceId)
        removals.forEach(state::remove)
        changes.forEach { (key, value) -> state.put(key, encodeValue(value)) }
        return commitState(workspaceId, state)
    }

    private fun ensureMigrated() {
        val version = raw.getInt(WORKSPACE_SCHEMA_VERSION_KEY, 0)
        if (version >= CURRENT_SCHEMA_VERSION && readIndex().isNotEmpty()) return
        if (version == 1 && readIndex().isNotEmpty()) {
            migrateFoldersToActiveWorkspace()
            raw.edit().putInt(WORKSPACE_SCHEMA_VERSION_KEY, CURRENT_SCHEMA_VERSION).commit()
            return
        }
        val id = idFactory()
        val main = WorkspaceSummary(id, "Main", 0)
        val state = JSONObject()
        raw.all.forEach { (key, value) -> if (WorkspaceKeys.owns(key)) state.put(key, encodeValue(value)) }
        raw.edit()
            .putString(WORKSPACE_INDEX_KEY, encodeIndex(listOf(main)))
            .putString(stateKey(id), state.toString())
            .putString(ACTIVE_WORKSPACE_ID_KEY, id)
            .putString(EDITING_WORKSPACE_ID_KEY, id)
            .putInt(WORKSPACE_SCHEMA_VERSION_KEY, CURRENT_SCHEMA_VERSION)
            .commit()
    }

    /** V1 kept folders global. Preserve them in the workspace that was active during upgrade. */
    private fun migrateFoldersToActiveWorkspace() {
        val index = readIndex()
        val targetId = raw.getString(ACTIVE_WORKSPACE_ID_KEY, null)
            ?.takeIf { id -> index.any { it.id == id } }
            ?: index.first().id
        val state = readState(targetId)
        raw.all.forEach { (key, value) ->
            if (key == "folder_ids" ||
                key.startsWith("folder_") && (key.endsWith("_name") || key.endsWith("_children") || key.endsWith("_studio"))) {
                state.put(key, encodeValue(value))
            }
        }
        writeState(targetId, state)
    }

    private fun byId(id: String?): WorkspaceSummary? = list().firstOrNull { it.id == id }
    private fun requireWorkspace(id: String) { require(byId(id) != null) { "Unknown workspace: $id" } }
    private fun stateKey(id: String) = "$WORKSPACE_STATE_PREFIX$id"

    private fun readState(id: String): JSONObject {
        val rawState = raw.getString(stateKey(id), "{}") ?: "{}"
        stateCache[id]?.let { (cached, parsed) -> if (cached === rawState || cached == rawState) return parsed }
        val parsed = runCatching { JSONObject(rawState) }.getOrElse { JSONObject() }
        stateCache[id] = rawState to parsed
        return parsed
    }

    /** Serialize + persist one workspace document, keeping the parsed cache consistent on success. */
    private fun commitState(id: String, state: JSONObject): Boolean {
        val serialized = state.toString()
        val committed = raw.edit().putString(stateKey(id), serialized).commit()
        if (committed) stateCache[id] = serialized to state else stateCache.remove(id)
        return committed
    }

    private fun writeState(id: String, state: JSONObject) { commitState(id, state) }
    private fun readIndex(): List<WorkspaceSummary> = runCatching {
        val array = JSONArray(raw.getString(WORKSPACE_INDEX_KEY, "[]") ?: "[]")
        (0 until array.length()).map { index -> array.getJSONObject(index).let { WorkspaceSummary(it.getString("id"), it.getString("name"), index) } }
    }.getOrDefault(emptyList())
    private fun writeIndex(items: List<WorkspaceSummary>) { raw.edit().putString(WORKSPACE_INDEX_KEY, encodeIndex(items)).commit() }
    private fun encodeIndex(items: List<WorkspaceSummary>) = JSONArray().apply { items.sortedBy { it.order }.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } }.toString()

    private fun encodeValue(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Set<*> -> JSONObject().put("type", "stringSet").put("value", JSONArray(value.filterIsInstance<String>()))
        is Int -> JSONObject().put("type", "int").put("value", value)
        is Long -> JSONObject().put("type", "long").put("value", value)
        is Float -> JSONObject().put("type", "float").put("value", value.toDouble())
        is Boolean -> JSONObject().put("type", "boolean").put("value", value)
        else -> JSONObject().put("type", "string").put("value", value.toString())
    }
    private fun decodeValue(encoded: Any?): Any? {
        if (encoded == null || encoded === JSONObject.NULL) return null
        val objectValue = encoded as? JSONObject ?: return encoded
        return when (objectValue.optString("type")) {
            "stringSet" -> objectValue.getJSONArray("value").let { a -> (0 until a.length()).map(a::getString).toSet() }
            "int" -> objectValue.getInt("value")
            "long" -> objectValue.getLong("value")
            "float" -> objectValue.getDouble("value").toFloat()
            "boolean" -> objectValue.getBoolean("value")
            else -> objectValue.optString("value", null)
        }
    }
}

private class WorkspacePreferences(
    private val raw: SharedPreferences,
    private val repository: SharedPreferencesWorkspaceRepository,
    private val workspaceId: () -> String
) : SharedPreferences {
    private fun value(key: String): Any? = if (WorkspaceKeys.owns(key)) repository.readValue(workspaceId(), key) else raw.all[key]
    override fun getAll(): MutableMap<String, *> = raw.all.toMutableMap().apply {
        keys.filter(WorkspaceKeys::owns).forEach(::remove)
        putAll(repository.values(workspaceId()))
    }
    override fun getString(key: String, defValue: String?): String? = value(key) as? String ?: defValue
    @Suppress("UNCHECKED_CAST") override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = ((value(key) as? Set<String>)?.toMutableSet() ?: defValues)
    override fun getInt(key: String, defValue: Int) = value(key) as? Int ?: defValue
    override fun getLong(key: String, defValue: Long) = value(key) as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float) = value(key) as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = value(key) as? Boolean ?: defValue
    override fun contains(key: String) = if (WorkspaceKeys.owns(key)) repository.contains(workspaceId(), key) else raw.contains(key)
    override fun edit(): SharedPreferences.Editor = Editor(raw.edit(), repository, workspaceId)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = raw.registerOnSharedPreferenceChangeListener(listener)
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = raw.unregisterOnSharedPreferenceChangeListener(listener)

    private class Editor(private val global: SharedPreferences.Editor, private val repository: SharedPreferencesWorkspaceRepository, private val workspaceId: () -> String) : SharedPreferences.Editor {
        private val changes = linkedMapOf<String, Any?>(); private val removals = linkedSetOf<String>(); private var clear = false
        private fun put(key: String, value: Any?): SharedPreferences.Editor = apply { if (WorkspaceKeys.owns(key)) changes[key] = value else applyGlobal(key, value) }
        private fun applyGlobal(key: String, value: Any?) { when (value) { is String? -> global.putString(key, value); is Set<*> -> @Suppress("UNCHECKED_CAST") global.putStringSet(key, value as Set<String>); is Int -> global.putInt(key, value); is Long -> global.putLong(key, value); is Float -> global.putFloat(key, value); is Boolean -> global.putBoolean(key, value) } }
        override fun putString(k: String, v: String?) = put(k, v); override fun putStringSet(k: String, v: MutableSet<String>?) = put(k, v)
        override fun putInt(k: String, v: Int) = put(k, v); override fun putLong(k: String, v: Long) = put(k, v); override fun putFloat(k: String, v: Float) = put(k, v); override fun putBoolean(k: String, v: Boolean) = put(k, v)
        override fun remove(key: String) = apply { if (WorkspaceKeys.owns(key)) removals += key else global.remove(key) }
        override fun clear() = apply { clear = true; global.clear() }
        // Commit global editor changes first. Besides making listener ordering more intuitive, this
        // prevents an editor created before a workspace-state write from overwriting that state.
        override fun commit(): Boolean = global.commit() && repository.update(workspaceId(), changes, removals, clear)
        override fun apply() { global.apply(); repository.update(workspaceId(), changes, removals, clear) }
    }
}
