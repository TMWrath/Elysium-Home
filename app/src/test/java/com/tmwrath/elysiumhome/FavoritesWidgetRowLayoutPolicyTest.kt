package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesWidgetRowLayoutPolicyTest {
    @Test fun `short favorites row fills viewport and centers its items`() {
        val policy = FavoritesWidgetRowLayoutPolicy.forWidget()

        assertTrue(policy.fillViewport)
        assertEquals(FavoritesRowAlignment.CENTER, policy.alignment)
    }

    @Test fun `drawer favorites row keeps its existing start alignment`() {
        val policy = FavoritesWidgetRowLayoutPolicy.forDrawer()

        assertEquals(FavoritesRowAlignment.START, policy.alignment)
    }
}
