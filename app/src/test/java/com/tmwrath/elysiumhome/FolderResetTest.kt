package com.tmwrath.elysiumhome

import com.tmwrath.elysiumhome.workspaces.SharedPreferencesWorkspaceRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderResetTest {
    @Test
    fun resetClearsOnlyFoldersInTheCurrentWorkspace() {
        var nextId = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "workspace-${++nextId}" }
        val personalId = repository.active().id
        repository.preferences().edit()
            .putStringSet("folder_ids", setOf("personal"))
            .putString("folder_personal_name", "Personal")
            .putStringSet("folder_personal_children", setOf("app:camera"))
            .putString("folder_personal_studio", "style")
            .commit()

        val work = repository.create("Work")
        repository.activate(work.id)
        repository.preferences().edit()
            .putStringSet("folder_ids", setOf("work"))
            .putString("folder_work_name", "Work")
            .putStringSet("folder_work_children", setOf("app:mail"))
            .commit()

        assertEquals(setOf("work"), FolderReset.clear(repository.preferences()))
        assertEquals(emptySet<String>(), repository.preferences().getStringSet("folder_ids", emptySet()))
        assertNull(repository.preferences().getString("folder_work_name", null))

        repository.activate(personalId)
        assertEquals(setOf("personal"), repository.preferences().getStringSet("folder_ids", emptySet()))
        assertEquals("Personal", repository.preferences().getString("folder_personal_name", null))
        assertEquals("style", repository.preferences().getString("folder_personal_studio", null))
    }
}
