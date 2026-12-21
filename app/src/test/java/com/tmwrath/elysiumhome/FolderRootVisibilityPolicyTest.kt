package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderRootVisibilityPolicyTest {
    @Test
    fun `nested folders appear only inside their parent and not at drawer root`() {
        val allFolderIds = listOf("productivity", "ai", "shopping")
        val memberships = listOf(
            listOf("app:calendar", "folder:ai"),
            listOf("app:chatgpt"),
            listOf("app:store")
        )

        assertEquals(
            listOf("productivity", "shopping"),
            FolderRootVisibilityPolicy.rootFolderIds(allFolderIds, memberships)
        )
    }

    @Test
    fun `studio pinned membership also hides nested folder from root`() {
        val allFolderIds = listOf("health", "food")
        val persistedChildren = listOf(emptyList(), listOf("app:recipe"))
        val studioPinnedChildren = listOf(listOf("folder:food"), listOf("app:recipe"))

        assertEquals(
            listOf("health"),
            FolderRootVisibilityPolicy.rootFolderIds(
                allFolderIds,
                persistedChildren.zip(studioPinnedChildren).map { (legacy, pinned) -> legacy + pinned }
            )
        )
    }

    @Test
    fun `root projection preserves original folder order`() {
        assertEquals(
            listOf("zeta", "alpha"),
            FolderRootVisibilityPolicy.rootFolderIds(
                allFolderIds = listOf("zeta", "nested", "alpha"),
                memberships = listOf(listOf("folder:nested"))
            )
        )
    }
}
