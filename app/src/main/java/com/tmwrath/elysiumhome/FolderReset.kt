package com.tmwrath.elysiumhome

import android.content.SharedPreferences

/** Clears persisted folder records from the supplied workspace-scoped preferences only. */
object FolderReset {
    fun clear(prefs: SharedPreferences): Set<String> {
        val ids = prefs.getStringSet("folder_ids", emptySet())?.toSet().orEmpty()
        if (ids.isEmpty()) return emptySet()

        val editor = prefs.edit().putStringSet("folder_ids", emptySet())
        ids.forEach { id ->
            editor.remove("folder_${id}_name")
            editor.remove("folder_${id}_children")
            editor.remove("folder_${id}_studio")
        }
        editor.commit()
        return ids
    }
}
