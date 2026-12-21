package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderStudioMembershipSyncTest {
    @Test
    fun `legacy manual children repair an empty persisted studio state`() {
        val prefs = FakeSharedPreferences()
        val store = FolderStudioStore(prefs)
        val folderId = "shopping"
        val keys = listOf("app:com.amazon/.Main", "app:com.walmart/.Main")

        store.saveState(FolderStudioState(folderId = folderId))

        val loaded = store.loadState(folderId, legacyChildKeys = keys)

        assertEquals(keys, loaded.pinnedKeys)
    }

    @Test
    fun `persisted manual items merge a child added outside folder studio`() {
        val prefs = FakeSharedPreferences()
        val store = FolderStudioStore(prefs)
        val folderId = "shopping"
        val amazon = "app:com.amazon/.Main"
        val walmart = "app:com.walmart/.Main"

        store.saveState(FolderStudioState(folderId = folderId, pinnedKeys = listOf(amazon)))
        store.addPinnedKey(folderId, walmart, legacyChildKeys = listOf(amazon, walmart))

        assertEquals(listOf(amazon, walmart), store.loadState(folderId).pinnedKeys)
    }

    @Test
    fun `removing an app outside folder studio clears its pinned membership`() {
        val prefs = FakeSharedPreferences()
        val store = FolderStudioStore(prefs)
        val folderId = "shopping"
        val amazon = "app:com.amazon/.Main"
        val walmart = "app:com.walmart/.Main"

        store.saveState(FolderStudioState(folderId = folderId, pinnedKeys = listOf(amazon, walmart)))

        store.removePinnedKey(folderId, amazon)

        assertEquals(listOf(walmart), store.loadState(folderId).pinnedKeys)
    }

    @Test
    fun `removing an app from a smart folder excludes it from regeneration`() {
        val prefs = FakeSharedPreferences()
        val store = FolderStudioStore(prefs)
        val folderId = "video"
        val youtube = "app:com.google.android.youtube/.Main"

        store.saveState(
            FolderStudioState(
                folderId = folderId,
                rule = FolderRule(source = FolderRuleSource.CATEGORY, matchValue = "video")
            )
        )

        store.removePinnedKey(folderId, youtube)

        assertEquals(setOf(youtube), store.loadState(folderId).excludedKeys)
    }
}
