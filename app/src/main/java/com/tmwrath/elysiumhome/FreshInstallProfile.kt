package com.tmwrath.elysiumhome

import android.content.Context
import android.content.SharedPreferences
import com.tmwrath.elysiumhome.workspaces.ACTIVE_WORKSPACE_ID_KEY
import com.tmwrath.elysiumhome.workspaces.EDITING_WORKSPACE_ID_KEY
import com.tmwrath.elysiumhome.workspaces.WORKSPACE_SCHEMA_VERSION_KEY
import org.json.JSONArray
import org.json.JSONObject

private const val STARTER_WORKSPACE_ID = "elysium-starter-main"

data class FreshInstallProfile(
    val globals: Map<String, Any>,
    val workspaceState: Map<String, Any>
) {
    companion object {
        fun decode(raw: String): FreshInstallProfile {
            val root = JSONObject(raw)
            return FreshInstallProfile(
                globals = decodeObject(root.getJSONObject("globals")),
                workspaceState = decodeObject(root.getJSONObject("workspaceState"))
            )
        }

        fun installIfFresh(context: Context, prefs: SharedPreferences) {
            if (prefs.all.isNotEmpty()) return
            val raw = context.resources.openRawResource(R.raw.fresh_install_profile).bufferedReader().use { it.readText() }
            install(decode(raw), prefs)
        }

        internal fun install(profile: FreshInstallProfile, prefs: SharedPreferences) {
            val state = JSONObject()
            profile.workspaceState.forEach { (key, value) -> state.put(key, encodeWorkspaceValue(value)) }
            val editor = prefs.edit()
            profile.globals.forEach { (key, value) -> put(editor, key, value) }
            editor.putString("workspace_index_json", "[{\"id\":\"$STARTER_WORKSPACE_ID\",\"name\":\"Main\"}]")
                .putString("workspace_state_$STARTER_WORKSPACE_ID", state.toString())
                .putString(ACTIVE_WORKSPACE_ID_KEY, STARTER_WORKSPACE_ID)
                .putString(EDITING_WORKSPACE_ID_KEY, STARTER_WORKSPACE_ID)
                .putInt(WORKSPACE_SCHEMA_VERSION_KEY, 2)
                .commit()
        }

        private fun decodeObject(json: JSONObject): Map<String, Any> = json.keys().asSequence().associateWith { key ->
            when (val value = json.get(key)) {
                is JSONArray -> (0 until value.length()).map { value.getString(it) }.toSet()
                else -> value
            }
        }

        private fun encodeWorkspaceValue(value: Any): JSONObject = JSONObject().apply {
            when (value) {
                is Boolean -> { put("type", "boolean"); put("value", value) }
                is Int -> { put("type", "int"); put("value", value) }
                is Float -> { put("type", "float"); put("value", value) }
                is Set<*> -> { put("type", "stringSet"); put("value", JSONArray(value)) }
                else -> { put("type", "string"); put("value", value.toString()) }
            }
        }

        private fun put(editor: SharedPreferences.Editor, key: String, value: Any) {
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> editor.putString(key, value.toString())
            }
        }
    }
}
