package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SimpleClockPreviewPolicyTest {
    @Test
    fun `picker thumbnail uses a stable seven am label`() {
        assertEquals("7:00 AM", SimpleClockPreviewPolicy.timeLabel)
    }

    @Test
    fun `picker thumbnail is not a live clock`() {
        assertFalse(SimpleClockPreviewPolicy.isLive)
        assertEquals(42f, SimpleClockPreviewPolicy.textSp)
    }
}
