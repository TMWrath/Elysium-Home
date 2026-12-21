package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleFavoritesRowPolicyTest {
    @Test fun `simple favorites host is a compact text row, shorter than the old icon row`() {
        assertTrue(SimpleFavoritesRowPolicy.HOST_HEIGHT_DP < 64)
        assertTrue(SimpleFavoritesRowPolicy.HOST_HEIGHT_DP >= 32)
    }

    @Test fun `slots retain a readable minimum while allowing longer labels to expand`() {
        assertTrue(SimpleFavoritesRowPolicy.MIN_SLOT_WIDTH_DP >= 72)
    }

    @Test fun `separators appear only between neighboring items`() {
        assertFalse(SimpleFavoritesRowPolicy.showSeparatorBefore(index = 0, itemCount = 1))
        assertFalse(SimpleFavoritesRowPolicy.showSeparatorBefore(index = 0, itemCount = 3))
        assertTrue(SimpleFavoritesRowPolicy.showSeparatorBefore(index = 1, itemCount = 3))
        assertTrue(SimpleFavoritesRowPolicy.showSeparatorBefore(index = 2, itemCount = 3))
        assertFalse(SimpleFavoritesRowPolicy.showSeparatorBefore(index = 3, itemCount = 3))
    }

    @Test fun `divider color is exactly the active accent color, with no added opacity`() {
        assertEquals(0xFF3DDC84.toInt(), SimpleFavoritesRowPolicy.dividerColor(0xFF3DDC84.toInt()))
        assertEquals(0xFFFF5722.toInt(), SimpleFavoritesRowPolicy.dividerColor(0xFFFF5722.toInt()))
        assertEquals(0xFFEEEEEE.toInt(), SimpleFavoritesRowPolicy.dividerColor(0xFFEEEEEE.toInt()))
    }
}
