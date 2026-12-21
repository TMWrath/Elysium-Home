package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderActionsPolicyTest {
    @Test
    fun drawerAndSidebladeExposeTheSameFolderActions() {
        val expected = listOf(
            FolderAction.ADD_TO_DOCK,
            FolderAction.ADD_TO_HOME,
            FolderAction.EDIT,
            FolderAction.DELETE
        )
        assertEquals(expected, FolderActionsPolicy.actions(isDocked = false))
    }

    @Test
    fun dockedFolderUsesRemoveFromDockInTheSamePosition() {
        assertEquals(FolderAction.REMOVE_FROM_DOCK, FolderActionsPolicy.actions(isDocked = true).first())
    }

    @Test
    fun deletingFolderRemovesItsKeyFromEveryReferenceCollection() {
        val result = FolderReferenceCleanup.remove(
            folderId = "games",
            folderIds = setOf("games", "tools"),
            dockKeys = listOf("app:a", "folder:games", "folder:tools"),
            homeKeys = listOf("folder:games", "app:b"),
            childrenByFolder = mapOf("tools" to listOf("app:c", "folder:games"))
        )
        assertEquals(setOf("tools"), result.folderIds)
        assertEquals(listOf("app:a", "folder:tools"), result.dockKeys)
        assertEquals(listOf("app:b"), result.homeKeys)
        assertEquals(listOf("app:c"), result.childrenByFolder.getValue("tools"))
    }
}
