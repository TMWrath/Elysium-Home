package com.tmwrath.tmw

import org.junit.Assert.*
import org.junit.Test

class LiveGalleryTest {
    @Test fun homeAndLockCycle() {
        for (ms in 0L until 8000L) {
            val alpha = lockOpacity(ms)
            assertTrue(alpha in 0..255)
            when (ms % 4000) {
                in 0L..1500L -> assertEquals(0, alpha)
                in 2000L..3500L -> assertEquals(255, alpha)
            }
            assertTrue(kotlin.math.abs(alpha - lockOpacity(ms + 1)) <= 1)
        }
    }
}
