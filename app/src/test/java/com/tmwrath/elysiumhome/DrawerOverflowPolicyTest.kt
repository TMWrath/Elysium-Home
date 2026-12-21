package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerOverflowPolicyTest {
    @Test fun `controls stay hidden while grid cannot scroll in either direction`() {
        assertFalse(DrawerOverflowPolicy.hasOverflow(canScrollUp = false, canScrollDown = false))
    }

    @Test fun `controls show when more content exists below visible drawer`() {
        assertTrue(DrawerOverflowPolicy.hasOverflow(canScrollUp = false, canScrollDown = true))
    }

    @Test fun `controls remain available after scrolling away from top`() {
        assertTrue(DrawerOverflowPolicy.hasOverflow(canScrollUp = true, canScrollDown = false))
        assertTrue(DrawerOverflowPolicy.hasOverflow(canScrollUp = true, canScrollDown = true))
    }
}
