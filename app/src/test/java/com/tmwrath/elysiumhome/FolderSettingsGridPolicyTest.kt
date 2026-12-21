package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderSettingsGridPolicyTest {
    @Test
    fun `uses two columns at phone width`() {
        assertEquals(2, FolderSettingsGridPolicy.columnsForWidthDp(420))
    }

    @Test
    fun `uses four columns on wide fold layout`() {
        assertEquals(4, FolderSettingsGridPolicy.columnsForWidthDp(840))
    }

    @Test
    fun `switches to four columns only when tiles retain useful width`() {
        assertEquals(2, FolderSettingsGridPolicy.columnsForWidthDp(719))
        assertEquals(4, FolderSettingsGridPolicy.columnsForWidthDp(720))
    }
}
