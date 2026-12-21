package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingFolderPresetTest {
    @Test
    fun wrathPicksIncludesTopLevelShoppingFolder() {
        val shopping = FolderAppPresets.ALL.firstOrNull { it.id == "shopping" }
        assertNotNull(shopping)
        assertEquals("Shopping", shopping?.name)
        assertEquals(null, shopping?.parentPresetId)
        assertTrue(shopping?.isBundleMember == true)

        val bundle = FolderAppPresets.BUNDLES.first { it.id == "wrath_picks" }
        assertTrue(bundle.memberPresetIds.contains("shopping"))
        assertTrue(FolderAppPresets.resolveBundle(bundle).any { it.id == "shopping" })
    }
}
