package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSideMenuStaggerPolicyTest {

    private val count = 6

    @Test fun `entrance cascades top to bottom`() {
        assertEquals(0L, HomeSideMenuStaggerPolicy.enterDelayMs(0, count))
        for (i in 1 until count) {
            assertTrue(
                "row $i must enter after row ${i - 1}",
                HomeSideMenuStaggerPolicy.enterDelayMs(i, count) > HomeSideMenuStaggerPolicy.enterDelayMs(i - 1, count)
            )
        }
    }

    @Test fun `exit cascades bottom to top`() {
        assertEquals(0L, HomeSideMenuStaggerPolicy.exitDelayMs(count - 1, count))
        for (i in 1 until count) {
            assertTrue(
                "row $i must exit before row ${i - 1}",
                HomeSideMenuStaggerPolicy.exitDelayMs(i, count) < HomeSideMenuStaggerPolicy.exitDelayMs(i - 1, count)
            )
        }
    }

    @Test fun `exit total covers the slowest row`() {
        assertEquals(
            HomeSideMenuStaggerPolicy.exitDelayMs(0, count) + HomeSideMenuStaggerPolicy.ROW_DURATION_MS,
            HomeSideMenuStaggerPolicy.exitTotalMs(count)
        )
    }

    @Test fun `entrance total covers the slowest row`() {
        assertEquals(
            HomeSideMenuStaggerPolicy.enterDelayMs(count - 1, count) + HomeSideMenuStaggerPolicy.ROW_DURATION_MS,
            HomeSideMenuStaggerPolicy.enterTotalMs(count)
        )
    }

    @Test fun `row scale grades down from center toward edges`() {
        val center = HomeSideMenuStaggerPolicy.rowScale(2, count)
        assertEquals(1f, center, 0.001f)
        assertTrue(HomeSideMenuStaggerPolicy.rowScale(0, count) < HomeSideMenuStaggerPolicy.rowScale(1, count))
        assertTrue(HomeSideMenuStaggerPolicy.rowScale(1, count) < center)
        // Symmetric depth: top and bottom edges match.
        assertEquals(HomeSideMenuStaggerPolicy.rowScale(0, count), HomeSideMenuStaggerPolicy.rowScale(count - 1, count), 0.001f)
        // Depth stays subtle enough for readability and touch targets.
        assertTrue(HomeSideMenuStaggerPolicy.rowScale(0, count) >= 0.88f)
    }

    @Test fun `row inset is deepest at the edges and shallow at center`() {
        assertTrue(HomeSideMenuStaggerPolicy.rowInsetDp(0, count) > HomeSideMenuStaggerPolicy.rowInsetDp(1, count))
        assertTrue(HomeSideMenuStaggerPolicy.rowInsetDp(1, count) > HomeSideMenuStaggerPolicy.rowInsetDp(2, count))
        assertEquals(HomeSideMenuStaggerPolicy.rowInsetDp(0, count), HomeSideMenuStaggerPolicy.rowInsetDp(count - 1, count))
    }
}
