package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class DialogVisualContractTest {
    @Test fun `all compact dialogs use the approved black silver contract`() {
        assertEquals(22, DialogVisualContract.CORNER_RADIUS_DP)
        assertEquals(20, DialogVisualContract.HORIZONTAL_PADDING_DP)
        assertEquals(20, DialogVisualContract.TOP_PADDING_DP)
        assertEquals(18, DialogVisualContract.BOTTOM_PADDING_DP)
        assertEquals(20f, DialogVisualContract.TITLE_SIZE_SP)
        assertEquals(15f, DialogVisualContract.BODY_SIZE_SP)
        assertEquals(0.86f, DialogVisualContract.WIDTH_FRACTION)
        assertEquals(0.48f, DialogVisualContract.DIM_AMOUNT)
        assertEquals(14, DialogVisualContract.BUTTON_RADIUS_DP)
    }
}
